package com.coloros.shield

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Dịch vụ nền chặn ứng dụng KHÔNG CẦN QUYỀN TRỢ NĂNG:
 * - Dùng UsageStatsManager.queryEvents() đọc app đang mở ở foreground.
 * - Tối ưu pin: TỰ DỪNG vòng quét hoàn toàn khi tắt màn hình (ACTION_SCREEN_OFF)
 *   và tạm ngưng khi lớp phủ đang hiển thị.
 */
class UsageStatsBlockerService : Service() {

    private lateinit var prefs: PrefsManager
    private lateinit var overlayBlocker: OverlayBlocker
    private lateinit var usageStatsManager: UsageStatsManager
    private lateinit var powerManager: PowerManager
    private lateinit var alarmManager: AlarmManager

    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private var isDismissingOverlay = false
    private var lastQueryEndMs = 0L
    private val windowTracker = ForegroundWindowTracker()
    private var screenInteractive = true
    private var lastActivityBlockPkg: String? = null
    private var lastActivityBlockLogMs: Long = 0L
    private var lastBalAlertMs: Long = 0L
    private var lastActivityRelaunchMs: Long = 0L
    private var lastHomePushMs: Long = 0L
    private val recentEventKeys = LinkedHashMap<String, Long>()

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!isServiceRunning) return
            if (!shouldPollNow()) return
            checkForegroundAndEnforce()
            if (shouldPollNow()) {
                mainHandler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    private val hideOverlayAfterHomeRunnable = Runnable {
        try {
            if (::overlayBlocker.isInitialized) overlayBlocker.hide()
        } finally {
            isDismissingOverlay = false
            // Đợi đủ để app toàn màn hình kịp bắn ACTIVITY_STOPPED;
            // nếu là cửa sổ nổi chưa chịu đóng thì tracker vẫn giữ nó và chặn tiếp ngay!
            restartPollingIfNeeded(HOME_SETTLE_DELAY_MS)
        }
    }

    private val hideOverlayAfterUnlockRunnable = Runnable {
        try {
            if (::overlayBlocker.isInitialized) overlayBlocker.hide()
        } finally {
            isDismissingOverlay = false
            scheduleNextWakeupTimers()
            restartPollingIfNeeded(POLL_INTERVAL_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!::prefs.isInitialized || !::overlayBlocker.isInitialized) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    stopPolling()
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                ACTION_WAKEUP_CHECK -> {
                    screenInteractive = powerManager.isInteractive
                    prefs.pruneExpiredSessions()
                    prefs.clearExpiredEmergencyBreaks()
                    if (screenInteractive && !overlayBlocker.isShowing() && !isDismissingOverlay) {
                        checkForegroundAndEnforce()
                        restartPollingIfNeeded(POLL_INTERVAL_MS)
                    }
                    scheduleNextWakeupTimers()
                }
            }
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PrefsManager.KEY_MONITORING_MODE ||
            key == PrefsManager.KEY_AUTO_FALLBACK_USAGE ||
            key == PrefsManager.KEY_BLOCKING_ENABLED ||
            key == PrefsManager.KEY_APP_GROUPS_JSON ||
            key == PrefsManager.KEY_PAUSED_UNTIL_MS ||
            key == PrefsManager.KEY_GROUP_EMERGENCY_STATES_JSON ||
            key == PrefsManager.KEY_UNLOCKED_SESSIONS_JSON
        ) {
            mainHandler.post {
                if (!isEffectiveUsageEngine()) {
                    stopSelf()
                    return@post
                }
                updateNotification()
                scheduleNextWakeupTimers()
                if (!prefs.isBlockingActiveNow()) {
                    stopPolling()
                    overlayBlocker.hide()
                    isDismissingOverlay = false
                } else {
                    restartPollingIfNeeded(200L)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager.getInstance(applicationContext)
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        screenInteractive = powerManager.isInteractive
        lastQueryEndMs = System.currentTimeMillis() - INITIAL_LOOKBACK_MS

        overlayBlocker = OverlayBlocker(
            context = this,
            onTurnBackHomeRequested = { pkg, label, countAsTurnBack ->
                handleOverlayGoHome(pkg, label, countAsTurnBack)
            },
            onUnlockMinutesRequested = { pkg, label, minutes ->
                handleOverlayUnlockSession(pkg, label, minutes)
            },
            onUnexpectedDetach = {
                if (isServiceRunning && !isDismissingOverlay) {
                    restartPollingIfNeeded(250L)
                }
            }
        )

        ensureNotificationChannel()
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Không thể chạy ForegroundService: ${t.message}")
            stopSelf()
            return
        }

        prefs.registerChangeListener(prefsListener)
        registerScreenReceiver()
        isServiceRunning = true
        scheduleNextWakeupTimers()
        restartPollingIfNeeded(250L)
        Log.i(TAG, "UsageStatsBlockerService đã khởi chạy (chế độ không cần Trợ năng).")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!::prefs.isInitialized) return START_NOT_STICKY
        if (!isEffectiveUsageEngine()) {
            stopSelf()
            return START_NOT_STICKY
        }
        updateNotification()
        screenInteractive = powerManager.isInteractive
        restartPollingIfNeeded(200L)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun isEffectiveUsageEngine(): Boolean {
        val engine = MonitoringModeHelper.resolveEffectiveEngine(
            preferredMode = prefs.getMonitoringMode(),
            accessibilityConnected = AppBlockerService.isServiceConnected,
            usageStatsGranted = ColorOSIntents.hasUsageStatsPermission(this),
            autoFallbackEnabled = prefs.isAutoFallbackEnabled(),
            blockingEnabled = prefs.isBlockingEnabled()
        )
        return engine == MonitoringMode.USAGE_STATS
    }

    private fun shouldPollNow(): Boolean {
        return isServiceRunning &&
            screenInteractive &&
            !isDismissingOverlay &&
            ::overlayBlocker.isInitialized &&
            !overlayBlocker.isShowing() &&
            ::prefs.isInitialized &&
            isEffectiveUsageEngine() &&
            prefs.isBlockingActiveNow()
    }

    private fun restartPollingIfNeeded(delayMs: Long) {
        stopPolling()
        if (shouldPollNow()) {
            mainHandler.postDelayed(pollRunnable, delayMs)
        }
    }

    private fun stopPolling() {
        mainHandler.removeCallbacks(pollRunnable)
    }

    private fun checkForegroundAndEnforce() {
        val nowMs = System.currentTimeMillis()
        val queryStart = (lastQueryEndMs - QUERY_OVERLAP_MS).coerceAtLeast(nowMs - MAX_LOOKBACK_MS)
        ingestUsageEvents(queryStart, nowMs)
        lastQueryEndMs = nowMs

        if (overlayBlocker.isShowing() || isDismissingOverlay) return

        // Nếu BlockerActivity đang ở trên cùng và không có cửa sổ nổi khác vừa nổi lên đè lên nó -> không làm phiền.
        if (BlockerActivity.isActive && windowTracker.getLastResumedPackage() == packageName) return

        val visibleEntries = windowTracker.getVisibleEntries(excludePackage = packageName)
        if (visibleEntries.isEmpty()) return

        val mainIsForeground = MainActivity.isForeground
        val mainHasFocus = MainActivity.hasFocus
        val mainLastResumedTs = windowTracker.getLatestResumedTimestamp(packageName)
            ?: MainActivity.lastResumeMs.takeIf { it > 0L }

        val isPackageBlocked: (String) -> Boolean = { p -> prefs.findActiveGroupForPackage(p, nowMs) != null }
        var matchedRulePkg: String? = null
        var matchedObservedPkg: String? = null
        var matchedGroup: AppGroup? = null
        for ((candidatePkg, candidateTs) in visibleEntries) {
            if (mainIsForeground && !ForegroundWindowTracker.shouldAllowCandidateWhileHostResumed(
                    candidateTs = candidateTs,
                    hostLastResumedTs = mainLastResumedTs,
                    hostHasFocus = mainHasFocus
                )
            ) {
                continue
            }
            val rulePkg = SystemGuardPackages.resolveEffectiveRulePackage(candidatePkg, isPackageBlocked) ?: continue
            val activeGroup = prefs.findActiveGroupForPackage(rulePkg, nowMs) ?: continue
            val strictNow = ScheduleHelper.isGroupStrictEnforcedNow(activeGroup, nowMs)
            val unlockedNow = prefs.isTemporarilyUnlocked(rulePkg, nowMs)
            if (strictNow || !unlockedNow) {
                if (strictNow && unlockedNow) {
                    prefs.revokeTimedSession(rulePkg, nowMs)
                }
                matchedRulePkg = rulePkg
                matchedObservedPkg = candidatePkg
                matchedGroup = activeGroup
                break
            }
        }
        val currentRulePkg = matchedRulePkg ?: return
        val label = OverlayDataFactory.resolveAppLabel(this, currentRulePkg)
        val baseLaunchData = OverlayDataFactory.buildLaunchData(prefs, currentRulePkg, label, nowMs, matchedGroup)
        val likelyFloatingOverBlocker = BlockerActivity.isActive || visibleEntries.size > 1
        val launchData = if (likelyFloatingOverBlocker) {
            baseLaunchData.copy(floatingWindowNote = getString(R.string.overlay_floating_close_manual_note))
        } else {
            baseLaunchData
        }
        val useFullScreenActivity =
            SystemGuardPackages.isHideOverlaySensitive(matchedObservedPkg) ||
                SystemGuardPackages.isHideOverlaySensitive(currentRulePkg)

        if (useFullScreenActivity) {
            // Không bao giờ dùng TYPE_APPLICATION_OVERLAY cho Settings/Thông tin ứng dụng:
            // Android 12+ sẽ tự ẩn lớp phủ qua HIDE_OVERLAY_WINDOWS nhưng addView() vẫn trả về true,
            // khiến service ngừng quét trong khi màn hình bên dưới vẫn lộ hoàn toàn.
            val pushHomeFirst = shouldPushHomeForSensitiveWindow(
                likelyFloating = likelyFloatingOverBlocker,
                unlockAllowed = baseLaunchData.unlockAllowed,
                blockerAlreadyActive = BlockerActivity.isActive
            )
            val canAttemptLaunch = !BlockerActivity.isActive ||
                (nowMs - lastActivityRelaunchMs >= BAL_RELAUNCH_COOLDOWN_MS)
            if (canAttemptLaunch) {
                lastActivityRelaunchMs = nowMs
                val rulePkgForVerify = currentRulePkg
                val labelForVerify = label
                if (pushHomeFirst && nowMs - lastHomePushMs >= HOME_PUSH_COOLDOWN_MS) {
                    lastHomePushMs = nowMs
                    sendHomeIntent()
                    // Đợi ColorOS kịp thu gọn/đẩy cửa sổ nổi xuống rồi mới mở BlockerActivity.
                    mainHandler.postDelayed({
                        if (!isServiceRunning) return@postDelayed
                        val checkNow = System.currentTimeMillis()
                        val stillGroup = prefs.findActiveGroupForPackage(rulePkgForVerify, checkNow)
                        val stillStrict = stillGroup != null && ScheduleHelper.isGroupStrictEnforcedNow(stillGroup, checkNow)
                        if (stillGroup == null || (!stillStrict && prefs.isTemporarilyUnlocked(rulePkgForVerify, checkNow))) {
                            return@postDelayed
                        }
                        val launchedAfterHome = BlockerActivity.launch(this, rulePkgForVerify)
                        if (!launchedAfterHome && checkNow - lastBalAlertMs >= BAL_ALERT_COOLDOWN_MS) {
                            lastBalAlertMs = checkNow
                            postSettingsBlockFallbackNotification(rulePkgForVerify, labelForVerify)
                        }
                    }, HOME_THEN_BLOCKER_DELAY_MS)
                } else {
                    val launched = BlockerActivity.launch(this, currentRulePkg)
                    if (launched && !BlockerActivity.isActive) {
                        mainHandler.postDelayed({
                            if (isServiceRunning &&
                                !BlockerActivity.isActive &&
                                !MainActivity.isForeground
                            ) {
                                val checkNow = System.currentTimeMillis()
                                val stillGroup = prefs.findActiveGroupForPackage(rulePkgForVerify, checkNow)
                                val stillStrict = stillGroup != null && ScheduleHelper.isGroupStrictEnforcedNow(stillGroup, checkNow)
                                if (stillGroup != null && (stillStrict || !prefs.isTemporarilyUnlocked(rulePkgForVerify, checkNow))) {
                                    if (checkNow - lastHomePushMs >= HOME_PUSH_COOLDOWN_MS) {
                                        lastHomePushMs = checkNow
                                        sendHomeIntent()
                                    }
                                    try {
                                        startActivity(BlockerActivity.buildLaunchIntent(this, rulePkgForVerify))
                                    } catch (_: Throwable) {
                                        // Ignore.
                                    }
                                    if (checkNow - lastBalAlertMs >= BAL_ALERT_COOLDOWN_MS) {
                                        lastBalAlertMs = checkNow
                                        postSettingsBlockFallbackNotification(rulePkgForVerify, labelForVerify)
                                    }
                                }
                            }
                        }, 350L)
                    } else if (!launched) {
                        if (nowMs - lastHomePushMs >= HOME_PUSH_COOLDOWN_MS) {
                            lastHomePushMs = nowMs
                            sendHomeIntent()
                        }
                        if (nowMs - lastBalAlertMs >= BAL_ALERT_COOLDOWN_MS) {
                            lastBalAlertMs = nowMs
                            postSettingsBlockFallbackNotification(currentRulePkg, label)
                        }
                    }
                }

                if (lastActivityBlockPkg != currentRulePkg || nowMs - lastActivityBlockLogMs >= BLOCK_LOG_DEDUPE_MS) {
                    lastActivityBlockPkg = currentRulePkg
                    lastActivityBlockLogMs = nowMs
                    prefs.recordLogEvent(
                        type = "BLOCK",
                        packageName = currentRulePkg,
                        label = label,
                        minutes = 0,
                        nowMs = nowMs
                    )
                }
            }
            if (BlockerActivity.isActive && nowMs - lastBalAlertMs >= BAL_ALERT_COOLDOWN_MS) {
                lastBalAlertMs = nowMs
                postSettingsBlockFallbackNotification(currentRulePkg, label)
            }
            return
        }

        val shown = overlayBlocker.show(launchData)
        if (shown) {
            stopPolling()
            prefs.recordLogEvent(
                type = "BLOCK",
                packageName = currentRulePkg,
                label = label,
                minutes = 0,
                nowMs = nowMs
            )
        }
    }

    private fun ingestUsageEvents(startMs: Long, endMs: Long) {
        if (endMs <= startMs) return
        try {
            val events = usageStatsManager.queryEvents(startMs, endMs) ?: return
            val event = UsageEvents.Event()
            val trackMultiWindow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val mappedType = if (trackMultiWindow) {
                    when (event.eventType) {
                        UsageEvents.Event.ACTIVITY_RESUMED -> ForegroundWindowTracker.EVENT_ACTIVITY_RESUMED
                        UsageEvents.Event.ACTIVITY_PAUSED -> ForegroundWindowTracker.EVENT_ACTIVITY_PAUSED
                        UsageEvents.Event.ACTIVITY_STOPPED -> ForegroundWindowTracker.EVENT_ACTIVITY_STOPPED
                        else -> continue
                    }
                } else {
                    @Suppress("DEPRECATION")
                    when (event.eventType) {
                        UsageEvents.Event.MOVE_TO_FOREGROUND -> ForegroundWindowTracker.EVENT_ACTIVITY_RESUMED
                        UsageEvents.Event.MOVE_TO_BACKGROUND -> ForegroundWindowTracker.EVENT_ACTIVITY_PAUSED
                        else -> continue
                    }
                }
                val eventKey = "${event.packageName}|${event.className}|$mappedType|${event.timeStamp}"
                if (recentEventKeys.containsKey(eventKey)) {
                    continue
                }
                recentEventKeys[eventKey] = event.timeStamp
                windowTracker.onEvent(
                    packageName = event.packageName,
                    className = event.className,
                    eventType = mappedType,
                    timestampMs = event.timeStamp,
                    trackMultiWindow = trackMultiWindow
                )
            }
            val pruneBefore = startMs - QUERY_OVERLAP_MS
            val iterator = recentEventKeys.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().value < pruneBefore || recentEventKeys.size > MAX_RECENT_EVENT_KEYS) {
                    iterator.remove()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Lỗi đọc UsageEvents: ${t.message}")
        }
    }

    private fun sendHomeIntent(): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val pi = PendingIntent.getActivity(
                    this,
                    HOME_PENDING_INTENT_CODE,
                    homeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val options = android.app.ActivityOptions.makeBasic().apply {
                    pendingIntentBackgroundActivityStartMode =
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }.toBundle()
                pi.send(this, 0, null, null, null, null, options)
                return true
            } catch (t: Throwable) {
                Log.w(TAG, "PendingIntent Home lỗi: ${t.message}")
            }
        }
        return try {
            startActivity(homeIntent)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể mở Home intent: ${t.message}")
            false
        }
    }

    private fun handleOverlayGoHome(pkg: String, label: String, countAsTurnBack: Boolean) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true
        stopPolling()
        if (countAsTurnBack) {
            prefs.recordTurnBack(pkg, label)
        }
        sendHomeIntent()
        mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
    }

    private fun handleOverlayUnlockSession(pkg: String, label: String, minutes: Int) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true
        stopPolling()

        val nowMs = System.currentTimeMillis()
        val eligibility = OverlayDataFactory.evaluateUnlock(prefs, pkg, nowMs)
        if (!eligibility.allowed) {
            try {
                startActivity(Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                })
            } catch (_: Throwable) {
                // Ignore.
            }
            mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
            return
        }

        val safeMinutes = ScreenZenLogic.clampSessionMinutes(minutes, eligibility.maxGrantableMinutes) ?: 1
        prefs.grantTimedSession(pkg, label, safeMinutes, nowMs)
        mainHandler.postDelayed(hideOverlayAfterUnlockRunnable, HIDE_AFTER_UNLOCK_DELAY_MS)
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(ACTION_WAKEUP_CHECK)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenReceiver, filter)
            }
            receiverRegistered = true
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể đăng ký screenReceiver: ${t.message}")
        }
    }

    private fun wakeupPendingIntent(): PendingIntent {
        val intent = Intent(ACTION_WAKEUP_CHECK).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleNextWakeupTimers() {
        val nowMs = System.currentTimeMillis()
        val nextWakeupMs = prefs.getNextWakeupMs(nowMs) ?: return
        if (nextWakeupMs <= nowMs) return
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextWakeupMs + 150L,
                wakeupPendingIntent()
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể đặt AlarmManager wakeup: ${t.message}")
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.usage_service_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.usage_service_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val failover = MonitoringModeHelper.isFailoverActive(
            preferredMode = prefs.getMonitoringMode(),
            accessibilityConnected = AppBlockerService.isServiceConnected,
            usageStatsGranted = ColorOSIntents.hasUsageStatsPermission(this),
            autoFallbackEnabled = prefs.isAutoFallbackEnabled(),
            blockingEnabled = prefs.isBlockingEnabled()
        )
        val notifText = getString(
            if (failover) R.string.usage_service_notif_failover_text
            else R.string.usage_service_notif_text
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_overview)
            .setContentTitle(getString(R.string.usage_service_notif_title))
            .setContentText(notifText)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp)
            .build()
    }

    private fun updateNotification() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun postSettingsBlockFallbackNotification(rulePkg: String, label: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val alertChannel = NotificationChannel(
                    ALERT_CHANNEL_ID,
                    getString(R.string.usage_alert_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = getString(R.string.usage_alert_channel_desc)
                }
                nm.createNotificationChannel(alertChannel)
            }
            val openBlocker = PendingIntent.getActivity(
                this,
                ALERT_NOTIFICATION_ID,
                BlockerActivity.buildLaunchIntent(this, rulePkg),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nav_overview)
                .setContentTitle(getString(R.string.usage_bal_alert_title, label))
                .setContentText(getString(R.string.usage_bal_alert_body))
                .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.usage_bal_alert_body)))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openBlocker)
                .build()
            nm.notify(ALERT_NOTIFICATION_ID, notif)
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    override fun onDestroy() {
        isServiceRunning = false
        isDismissingOverlay = false
        stopPolling()
        windowTracker.clear()
        recentEventKeys.clear()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            alarmManager.cancel(wakeupPendingIntent())
        } catch (_: Throwable) {
            // Ignore.
        }
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: IllegalArgumentException) {
                // Ignore.
            }
            receiverRegistered = false
        }
        if (::prefs.isInitialized) {
            prefs.unregisterChangeListener(prefsListener)
        }
        if (::overlayBlocker.isInitialized) {
            overlayBlocker.hide()
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "UsageStatsBlocker"
        private const val CHANNEL_ID = "coloros_shield_monitor"
        private const val ALERT_CHANNEL_ID = "coloros_shield_settings_alert"
        private const val NOTIFICATION_ID = 3042
        private const val ALERT_NOTIFICATION_ID = 3049
        private const val ALARM_REQUEST_CODE = 3048
        private const val HOME_PENDING_INTENT_CODE = 3051
        private const val ACTION_WAKEUP_CHECK = "com.coloros.shield.ACTION_USAGE_WAKEUP_CHECK"
        private const val POLL_INTERVAL_MS = 650L
        private const val HOME_SETTLE_DELAY_MS = 850L
        private const val HOME_THEN_BLOCKER_DELAY_MS = 160L
        private const val INITIAL_LOOKBACK_MS = 120_000L
        private const val MAX_LOOKBACK_MS = 120_000L
        private const val HIDE_AFTER_HOME_DELAY_MS = 450L
        private const val HIDE_AFTER_UNLOCK_DELAY_MS = 120L
        private const val BLOCK_LOG_DEDUPE_MS = 1500L
        private const val BAL_ALERT_COOLDOWN_MS = 8000L
        private const val BAL_RELAUNCH_COOLDOWN_MS = 1200L
        private const val HOME_PUSH_COOLDOWN_MS = 1200L
        private const val QUERY_OVERLAP_MS = 1000L
        private const val MAX_RECENT_EVENT_KEYS = 256

        fun shouldPushHomeForSensitiveWindow(
            likelyFloating: Boolean,
            unlockAllowed: Boolean,
            blockerAlreadyActive: Boolean
        ): Boolean {
            return likelyFloating || blockerAlreadyActive || !unlockAllowed
        }

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun syncState(context: Context) {
            val appCtx = context.applicationContext
            val prefs = PrefsManager.getInstance(appCtx)
            val engine = MonitoringModeHelper.resolveEffectiveEngine(
                preferredMode = prefs.getMonitoringMode(),
                accessibilityConnected = AppBlockerService.isServiceConnected,
                usageStatsGranted = ColorOSIntents.hasUsageStatsPermission(appCtx),
                autoFallbackEnabled = prefs.isAutoFallbackEnabled(),
                blockingEnabled = prefs.isBlockingEnabled()
            )
            val shouldRun = engine == MonitoringMode.USAGE_STATS
            val intent = Intent(appCtx, UsageStatsBlockerService::class.java)
            if (shouldRun) {
                try {
                    ContextCompat.startForegroundService(appCtx, intent)
                } catch (t: Throwable) {
                    Log.w(TAG, "Không thể khởi động UsageStatsBlockerService: ${t.message}")
                }
            } else if (isServiceRunning) {
                appCtx.stopService(intent)
            }
        }
    }
}
