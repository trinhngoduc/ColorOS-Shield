package com.coloros.shield

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Calendar

/**
 * Dịch vụ Trợ năng cho ColorOS 16 (Oppo):
 * - Chống chớp tắt Overlay tuyệt đối (3 nguyên tắc cốt lõi).
 * - Kết hợp Handler + AlarmManager (setAndAllowWhileIdle) + ACTION_SCREEN_ON để tự khóa lại đúng giờ kể cả sau Doze.
 */
class AppBlockerService : AccessibilityService() {

    private lateinit var prefs: PrefsManager
    private lateinit var overlayBlocker: OverlayBlocker
    private lateinit var alarmManager: AlarmManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false

    @Volatile
    private var lastEventPackage: String? = null

    private var scanPending = false
    private var isDismissingOverlay = false

    private val debouncedScanRunnable = Runnable {
        scanPending = false
        if (!isDismissingOverlay && !overlayBlocker.isShowing()) {
            scanAndEnforce(eventPackage = lastEventPackage)
        }
    }

    private val hideOverlayAfterHomeRunnable = Runnable {
        try {
            if (::overlayBlocker.isInitialized) {
                overlayBlocker.hide()
            }
        } finally {
            lastEventPackage = null
            isDismissingOverlay = false
        }
    }

    private val hideOverlayAfterUnlockRunnable = Runnable {
        try {
            if (::overlayBlocker.isInitialized) {
                overlayBlocker.hide()
            }
        } finally {
            isDismissingOverlay = false
            scheduleNextWakeupTimers()
        }
    }

    private val nextWakeupRunnable = Runnable {
        handleWakeupCheck()
    }

    private val wakeupReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!::prefs.isInitialized || !::overlayBlocker.isInitialized) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                ACTION_WAKEUP_CHECK -> handleWakeupCheck()
            }
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PrefsManager.KEY_BLOCKING_ENABLED ||
            key == PrefsManager.KEY_APP_GROUPS_JSON ||
            key == PrefsManager.KEY_PAUSED_UNTIL_MS ||
            key == PrefsManager.KEY_UNLOCKED_SESSIONS_JSON
        ) {
            mainHandler.post {
                scheduleNextWakeupTimers()
                if (!prefs.isBlockingActiveNow()) {
                    cancelPendingScan()
                    cancelPendingHide()
                    isDismissingOverlay = false
                    overlayBlocker.hide()
                } else if (!overlayBlocker.isShowing() && !isDismissingOverlay) {
                    scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = PrefsManager.getInstance(applicationContext)
        prefs.registerChangeListener(prefsListener)
        alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager

        overlayBlocker = OverlayBlocker(
            context = this,
            onTurnBackHomeRequested = { pkg, label, isTurnBack ->
                handleOverlayGoHome(pkg, label, isTurnBack)
            },
            onUnlockMinutesRequested = { pkg, label, minutes ->
                handleOverlayUnlockSession(pkg, label, minutes)
            }
        )

        registerWakeupReceiver()

        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED
        info.flags = info.flags or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.notificationTimeout = NOTIFICATION_TIMEOUT_MS
        serviceInfo = info

        isServiceConnected = true
        Log.i(TAG, "AppBlockerService đã kết nối (ScreenZen + Doze wakeup + anti-flicker).")

        prefs.pruneExpiredSessions()
        scheduleNextWakeupTimers()
        if (prefs.isBlockingActiveNow()) {
            scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
        }
    }

    private fun registerWakeupReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(ACTION_WAKEUP_CHECK)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(wakeupReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(wakeupReceiver, filter)
            }
            receiverRegistered = true
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể đăng ký wakeupReceiver: ${t.message}")
        }
    }

    private fun handleWakeupCheck() {
        if (!::prefs.isInitialized || !::overlayBlocker.isInitialized) return
        prefs.pruneExpiredSessions()
        if (prefs.isBlockingActiveNow() && !overlayBlocker.isShowing() && !isDismissingOverlay) {
            scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
        }
        scheduleNextWakeupTimers()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::prefs.isInitialized || !::overlayBlocker.isInitialized) return

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        val eventPkg = event.packageName?.toString()
        if (eventPkg == packageName) {
            return
        }

        if (!prefs.isBlockingActiveNow()) {
            return
        }

        if (overlayBlocker.isShowing() || isDismissingOverlay) {
            return
        }

        if (!eventPkg.isNullOrBlank()) {
            lastEventPackage = eventPkg
        }

        scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
    }

    private fun scanAndEnforce(eventPackage: String?) {
        if (!prefs.isBlockingActiveNow() || overlayBlocker.isShowing() || isDismissingOverlay) {
            return
        }

        val appGroups = prefs.getAppGroups()
        if (appGroups.isEmpty() && prefs.getBlockedPackages().isEmpty()) {
            return
        }

        val nowMs = System.currentTimeMillis()
        val currentWindows: List<AccessibilityWindowInfo> = try {
            windows ?: emptyList()
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể lấy danh sách windows: ${t.message}")
            emptyList()
        }

        var matchedPackage: String? = null
        var appWindowCount = 0
        var sawNullRootAppWindow = false

        for (window in currentWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                continue
            }
            appWindowCount++

            var rootNode: AccessibilityNodeInfo? = null
            try {
                rootNode = window.root
                if (rootNode == null) {
                    sawNullRootAppWindow = true
                } else {
                    val pkg = rootNode.packageName?.toString()
                    val candidateGroup = if (!pkg.isNullOrBlank() && pkg != packageName) {
                        prefs.findActiveGroupForPackage(pkg, nowMs)
                    } else null
                    val inDetox = candidateGroup != null && GroupTimerHelper.isDetoxActiveNow(candidateGroup, nowMs)
                    if (candidateGroup != null && (inDetox || !prefs.isTemporarilyUnlocked(pkg!!, nowMs))) {
                        matchedPackage = pkg
                        break
                    }
                }
            } catch (t: Throwable) {
                sawNullRootAppWindow = true
                Log.w(TAG, "Bỏ qua lỗi đọc root window id=${window.id}: ${t.message}")
            } finally {
                recycleNodeSafely(rootNode)
            }
        }

        if (matchedPackage == null && (sawNullRootAppWindow || appWindowCount == 0)) {
            if (!eventPackage.isNullOrBlank() && eventPackage != packageName) {
                val fallbackGroup = prefs.findActiveGroupForPackage(eventPackage, nowMs)
                val inDetox = fallbackGroup != null && GroupTimerHelper.isDetoxActiveNow(fallbackGroup, nowMs)
                if (fallbackGroup != null && (inDetox || !prefs.isTemporarilyUnlocked(eventPackage, nowMs))) {
                    matchedPackage = eventPackage
                }
            }
        }

        if (matchedPackage != null) {
            val activeGroup = prefs.findActiveGroupForPackage(matchedPackage, nowMs)
            val label = resolveAppLabel(matchedPackage)
            val launchData = buildOverlayLaunchData(matchedPackage, label, nowMs, activeGroup)
            val shown = overlayBlocker.show(launchData)
            if (shown) {
                prefs.recordLogEvent(
                    type = "BLOCK",
                    packageName = matchedPackage,
                    label = label,
                    minutes = 0,
                    nowMs = nowMs
                )
            }
        }
    }

    private fun buildOverlayLaunchData(
        pkg: String,
        label: String,
        nowMs: Long,
        group: AppGroup?
    ): OverlayLaunchData {
        val rules = group?.rules ?: prefs.getScreenZenRules()
        val schedule = group?.schedule ?: prefs.getScheduleConfig()
        val opensToday = prefs.getDailyOpens(pkg, nowMs)
        val minutesUsedToday = prefs.getDailyMinutesUsed(pkg, nowMs)
        val evalCalendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val resolvedAction = if (group != null) {
            ScheduleHelper.resolveActionAt(group, evalCalendar)
        } else {
            ScheduleHelper.resolveActionAt(schedule, rules.mode, evalCalendar)
        }
        val inStrictSchedule = resolvedAction == WindowAction.STRICT
        val cooldownRemainingMs = prefs.getCooldownRemainingMs(pkg, rules.cooldownMinutes, nowMs)

        val detoxRemainingMs = if (group != null && GroupTimerHelper.isDetoxActiveNow(group, nowMs)) {
            (group.detoxUntilMs - nowMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val eligibility = ScreenZenLogic.evaluateUnlockEligibility(
            rules = rules,
            inStrictScheduleWindow = inStrictSchedule,
            dailyOpensUsed = opensToday,
            dailyMinutesUsed = minutesUsedToday,
            detoxRemainingMs = detoxRemainingMs,
            cooldownRemainingMs = cooldownRemainingMs,
            windowAction = resolvedAction
        )
        val pauseSeconds = if (eligibility.allowed) {
            ScreenZenLogic.computePauseSeconds(
                basePauseSeconds = rules.basePauseSeconds,
                extraPerOpenSeconds = rules.extraPausePerOpenSeconds,
                opensToday = opensToday
            )
        } else {
            0
        }
        val prompts = prefs.getCustomMindfulPrompts()
        val promptText = prompts[(opensToday + prefs.getTodayTurnBacks(nowMs)) % prompts.size]

        return OverlayLaunchData(
            packageName = pkg,
            appLabel = label,
            pauseSeconds = pauseSeconds,
            opensToday = opensToday,
            maxDailyOpens = rules.maxDailyOpensPerApp,
            minutesUsedToday = minutesUsedToday,
            maxDailyMinutes = rules.maxDailyMinutesPerApp,
            maxGrantableMinutes = eligibility.maxGrantableMinutes,
            unlockAllowed = eligibility.allowed,
            statusMessage = eligibility.reason,
            promptText = promptText,
            turnBacksToday = prefs.getTodayTurnBacks(nowMs),
            isPreviewMode = false,
            groupName = group?.name.orEmpty()
        )
    }

    private fun handleOverlayGoHome(pkg: String, label: String, countAsTurnBack: Boolean) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true

        if (countAsTurnBack) {
            prefs.recordTurnBack(pkg, label)
        }

        cancelPendingScan()
        cancelPendingHide()
        lastEventPackage = null

        performGlobalAction(GLOBAL_ACTION_HOME)
        mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
    }

    private fun handleOverlayUnlockSession(pkg: String, label: String, minutes: Int) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true

        val nowMs = System.currentTimeMillis()
        val activeGroup = prefs.findActiveGroupForPackage(pkg, nowMs)
        val rules = activeGroup?.rules ?: prefs.getScreenZenRules()
        val schedule = activeGroup?.schedule ?: prefs.getScheduleConfig()
        val evalCalendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val resolvedAction = if (activeGroup != null) {
            ScheduleHelper.resolveActionAt(activeGroup, evalCalendar)
        } else {
            ScheduleHelper.resolveActionAt(schedule, rules.mode, evalCalendar)
        }
        val inStrictSchedule = resolvedAction == WindowAction.STRICT
        val cooldownRemainingMs = prefs.getCooldownRemainingMs(pkg, rules.cooldownMinutes, nowMs)
        val detoxRemainingMs = if (activeGroup != null && GroupTimerHelper.isDetoxActiveNow(activeGroup, nowMs)) {
            (activeGroup.detoxUntilMs - nowMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val eligibility = ScreenZenLogic.evaluateUnlockEligibility(
            rules = rules,
            inStrictScheduleWindow = inStrictSchedule,
            dailyOpensUsed = prefs.getDailyOpens(pkg, nowMs),
            dailyMinutesUsed = prefs.getDailyMinutesUsed(pkg, nowMs),
            detoxRemainingMs = detoxRemainingMs,
            cooldownRemainingMs = cooldownRemainingMs,
            windowAction = resolvedAction
        )
        if (!eligibility.allowed) {
            cancelPendingScan()
            cancelPendingHide()
            performGlobalAction(GLOBAL_ACTION_HOME)
            mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
            return
        }

        val safeMinutes = ScreenZenLogic.clampSessionMinutes(minutes, eligibility.maxGrantableMinutes) ?: 1
        prefs.grantTimedSession(pkg, label, safeMinutes, nowMs)

        cancelPendingScan()
        cancelPendingHide()
        lastEventPackage = null

        mainHandler.postDelayed(hideOverlayAfterUnlockRunnable, HIDE_AFTER_UNLOCK_DELAY_MS)
    }

    private fun scheduleDebouncedScan(delayMs: Long) {
        if (scanPending) return
        scanPending = true
        mainHandler.postDelayed(debouncedScanRunnable, delayMs)
    }

    private fun cancelPendingScan() {
        if (scanPending) {
            mainHandler.removeCallbacks(debouncedScanRunnable)
            scanPending = false
        }
    }

    private fun cancelPendingHide() {
        mainHandler.removeCallbacks(hideOverlayAfterHomeRunnable)
        mainHandler.removeCallbacks(hideOverlayAfterUnlockRunnable)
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
        mainHandler.removeCallbacks(nextWakeupRunnable)

        val nowMs = System.currentTimeMillis()
        val nextWakeupMs = prefs.getNextWakeupMs(nowMs)
        val rawDelay = if (nextWakeupMs != null) {
            (nextWakeupMs - nowMs).coerceAtLeast(100L) + 150L
        } else {
            MAX_WAKEUP_DELAY_MS
        }
        val safeDelay = rawDelay.coerceAtMost(MAX_WAKEUP_DELAY_MS)
        mainHandler.postDelayed(nextWakeupRunnable, safeDelay)

        if (::alarmManager.isInitialized) {
            try {
                val triggerAtMs = nowMs + safeDelay
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    wakeupPendingIntent()
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Không thể đặt AlarmManager wakeup: ${t.message}")
            }
        }
    }

    private fun cancelWakeupAlarm() {
        if (::alarmManager.isInitialized) {
            try {
                alarmManager.cancel(wakeupPendingIntent())
            } catch (_: Throwable) {
                // Ignore if already canceled.
            }
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleNodeSafely(node: AccessibilityNodeInfo?) {
        if (node == null) return
        try {
            node.recycle()
        } catch (_: IllegalStateException) {
            // Node đã được hệ thống recycle trước đó.
        }
    }

    override fun onInterrupt() {
        cancelPendingScan()
        cancelPendingHide()
        isDismissingOverlay = false
        if (::overlayBlocker.isInitialized) {
            overlayBlocker.hide()
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        isServiceConnected = false
        isDismissingOverlay = false
        cancelPendingScan()
        cancelPendingHide()
        cancelWakeupAlarm()
        if (receiverRegistered) {
            try {
                unregisterReceiver(wakeupReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered.
            }
            receiverRegistered = false
        }
        mainHandler.removeCallbacksAndMessages(null)
        if (::prefs.isInitialized) {
            prefs.unregisterChangeListener(prefsListener)
        }
        if (::overlayBlocker.isInitialized) {
            overlayBlocker.hide()
        }
    }

    companion object {
        private const val TAG = "AppBlockerService"
        private const val ACTION_WAKEUP_CHECK = "com.coloros.shield.ACTION_WAKEUP_CHECK"
        private const val ALARM_REQUEST_CODE = 2048
        private const val NOTIFICATION_TIMEOUT_MS = 100L
        private const val EVENT_DEBOUNCE_MS = 180L
        private const val HIDE_AFTER_HOME_DELAY_MS = 400L
        private const val HIDE_AFTER_UNLOCK_DELAY_MS = 120L
        private const val MAX_WAKEUP_DELAY_MS = 6 * 60 * 60_000L

        @Volatile
        var isServiceConnected: Boolean = false
            private set
    }
}
