package com.coloros.shield

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Path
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

    private val sharedHostTracker = SharedHostAppFilter.SessionTracker()

    private var scanPending = false
    private var isDismissingOverlay = false
    private var lastActivityBlockPkg: String? = null
    private var lastActivityBlockLogMs: Long = 0L
    private enum class FloatingClosePhase {
        IDLE,
        WAIT_RECENTS_OPEN,
        SWIPE_TARGET_CARD,
        VERIFY_AND_HOME
    }

    private var pendingCloseFloatingPkg: String? = null
    private var pendingCloseFloatingLabel: String? = null
    private var floatingClosePhase: FloatingClosePhase = FloatingClosePhase.IDLE
    private var floatingCloseRetryCount: Int = 0
    private var pendingHomeAfterExpand: Boolean = false

    private val debouncedScanRunnable = Runnable {
        scanPending = false
        if (!isDismissingOverlay && !overlayBlocker.isShowing()) {
            scanAndEnforce(eventPackage = lastEventPackage)
        }
    }

    private val hideOverlayAfterHomeRunnable = object : Runnable {
        override fun run() {
            val targetPkg = pendingCloseFloatingPkg
            val targetLabel = pendingCloseFloatingLabel.orEmpty()
            val screenW = resources.displayMetrics.widthPixels
            val screenH = resources.displayMetrics.heightPixels
            val currentWindows = try {
                windows ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }

            if (pendingHomeAfterExpand) {
                pendingHomeAfterExpand = false
                performGlobalAction(GLOBAL_ACTION_HOME)
                mainHandler.postDelayed(this, HIDE_AFTER_HOME_DELAY_MS)
                return
            }

            when (floatingClosePhase) {
                FloatingClosePhase.WAIT_RECENTS_OPEN -> {
                    val recentsOpen = FloatingWindowCloser.isRecentsVisible(currentWindows, packageName)
                    if (!recentsOpen && floatingCloseRetryCount < 2) {
                        floatingCloseRetryCount++
                        mainHandler.postDelayed(this, RECENTS_RETRY_MS)
                        return
                    }
                    // Ẩn lớp phủ sau khi Recents đã mở để cử chỉ vuốt chạm đúng thẻ ứng dụng
                    if (::overlayBlocker.isInitialized) {
                        overlayBlocker.hide()
                    }
                    floatingClosePhase = FloatingClosePhase.SWIPE_TARGET_CARD
                    floatingCloseRetryCount = 0
                    mainHandler.postDelayed(this, RECENTS_SETTLE_MS)
                    return
                }

                FloatingClosePhase.SWIPE_TARGET_CARD -> {
                    if (!targetPkg.isNullOrBlank()) {
                        val recentsTarget = FloatingWindowCloser.findRecentsTarget(
                            windows = currentWindows,
                            ownPackage = packageName,
                            targetLabel = targetLabel,
                            screenWidth = screenW,
                            screenHeight = screenH
                        )
                        if (recentsTarget != null) {
                            // Ưu tiên nút đóng riêng của thẻ (nếu launcher hỗ trợ)
                            if (FloatingWindowCloser.tryClickCloseNode(recentsTarget.closeNode)) {
                                floatingClosePhase = FloatingClosePhase.VERIFY_AND_HOME
                                mainHandler.postDelayed(this, RECENTS_AFTER_DISMISS_MS)
                                return
                            }
                            // ColorOS mặc định dùng cử chỉ vuốt lên trên thẻ để xóa khỏi Lịch sử & tắt cửa sổ nổi
                            val swipe = FloatingWindowCloser.computeRecentsSwipeUp(
                                cardLeft = recentsTarget.cardBounds.left,
                                cardTop = recentsTarget.cardBounds.top,
                                cardRight = recentsTarget.cardBounds.right,
                                cardBottom = recentsTarget.cardBounds.bottom,
                                screenWidth = screenW,
                                screenHeight = screenH
                            )
                            if (swipe != null && dispatchSwipeGesture(swipe)) {
                                floatingClosePhase = FloatingClosePhase.VERIFY_AND_HOME
                                mainHandler.postDelayed(this, swipe.durationMs + RECENTS_AFTER_DISMISS_MS)
                                return
                            }
                        }

                        if (floatingCloseRetryCount < 1) {
                            floatingCloseRetryCount++
                            mainHandler.postDelayed(this, RECENTS_RETRY_MS)
                            return
                        }

                        // Dự phòng cuối nếu không tìm thấy thẻ trong Lịch sử
                        if (FloatingWindowCloser.tryCloseFloatingWindow(currentWindows, targetPkg, screenW, screenH)) {
                            floatingClosePhase = FloatingClosePhase.VERIFY_AND_HOME
                            mainHandler.postDelayed(this, FLOATING_CLOSE_VERIFY_MS)
                            return
                        }
                        if (FloatingWindowCloser.tryExpandFloatingWindow(currentWindows, targetPkg, screenW, screenH)) {
                            pendingHomeAfterExpand = true
                            floatingClosePhase = FloatingClosePhase.IDLE
                            mainHandler.postDelayed(this, FLOATING_EXPAND_WAIT_MS)
                            return
                        }

                        // Vẫn không tự đóng được -> quay về và báo người dùng vuốt tắt trong Lịch sử
                        showFloatingManualWarning(targetPkg)
                        return
                    }
                }

                FloatingClosePhase.VERIFY_AND_HOME -> {
                    floatingClosePhase = FloatingClosePhase.IDLE
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    mainHandler.postDelayed(this, HIDE_AFTER_HOME_DELAY_MS)
                    return
                }

                FloatingClosePhase.IDLE -> Unit
            }

            if (!targetPkg.isNullOrBlank() &&
                FloatingWindowCloser.hasFloatingWindowForPackage(currentWindows, targetPkg, screenW, screenH)
            ) {
                showFloatingManualWarning(targetPkg)
                return
            }

            resetOverlayDismissState()
        }
    }

    private fun dispatchSwipeGesture(spec: FloatingWindowCloser.SwipeSpec): Boolean {
        return try {
            val path = Path().apply {
                moveTo(spec.startX, spec.startY)
                lineTo(spec.endX, spec.endY)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, spec.durationMs))
                .build()
            dispatchGesture(gesture, null, mainHandler)
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể vuốt tắt thẻ trong Lịch sử: ${t.message}")
            false
        }
    }

    private fun showFloatingManualWarning(targetPkg: String) {
        pendingCloseFloatingPkg = null
        pendingCloseFloatingLabel = null
        floatingClosePhase = FloatingClosePhase.IDLE
        floatingCloseRetryCount = 0
        pendingHomeAfterExpand = false
        isDismissingOverlay = false
        lastEventPackage = targetPkg
        val nowMs = System.currentTimeMillis()
        val activeGroup = prefs.findActiveGroupForPackage(targetPkg, nowMs)
        if (activeGroup != null && ::overlayBlocker.isInitialized) {
            val label = OverlayDataFactory.resolveAppLabel(this@AppBlockerService, targetPkg)
            val baseData = OverlayDataFactory.buildLaunchData(prefs, targetPkg, label, nowMs, activeGroup)
            overlayBlocker.hide()
            overlayBlocker.show(
                baseData.copy(
                    floatingWindowNote = getString(R.string.overlay_floating_close_manual_note)
                )
            )
        }
    }

    private fun resetOverlayDismissState() {
        try {
            if (::overlayBlocker.isInitialized) {
                overlayBlocker.hide()
            }
        } finally {
            pendingCloseFloatingPkg = null
            pendingCloseFloatingLabel = null
            floatingClosePhase = FloatingClosePhase.IDLE
            floatingCloseRetryCount = 0
            pendingHomeAfterExpand = false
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
            key == PrefsManager.KEY_UNLOCKED_SESSIONS_JSON ||
            key == PrefsManager.KEY_SMART_EXCLUDE_SUB_APPS ||
            key == PrefsManager.KEY_MONITORING_MODE ||
            key == PrefsManager.KEY_AUTO_FALLBACK_USAGE
        ) {
            mainHandler.post {
                scheduleNextWakeupTimers()
                if (prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY || !prefs.isBlockingActiveNow()) {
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
        UsageStatsBlockerService.syncState(applicationContext)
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

        if (prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY || !prefs.isBlockingActiveNow()) {
            return
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val eventCls = event.className?.toString()
            val nowMs = System.currentTimeMillis()
            sharedHostTracker.onWindowStateEvent(
                eventPackage = eventPkg,
                eventClassName = eventCls,
                nowMs = nowMs,
                isCompanionBlocked = { pkg -> prefs.findActiveGroupForPackage(pkg, nowMs) != null }
            )
        }

        if (overlayBlocker.isShowing() || isDismissingOverlay) {
            return
        }

        if (!eventPkg.isNullOrBlank() &&
            eventPkg != "com.android.systemui" &&
            eventPkg != "android"
        ) {
            lastEventPackage = eventPkg
        }

        scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
    }

    private fun scanAndEnforce(eventPackage: String?) {
        if (prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY ||
            !prefs.isBlockingActiveNow() ||
            overlayBlocker.isShowing() ||
            BlockerActivity.isActive ||
            isDismissingOverlay
        ) {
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

        val smartExclude = prefs.isSmartExcludeSubAppsEnabled()
        val isCompanionBlocked: (String) -> Boolean = { p -> prefs.findActiveGroupForPackage(p, nowMs) != null }
        var matchedRulePackage: String? = null
        var matchedObservedPackage: String? = null
        var appWindowCount = 0
        var sawNullRootAppWindow = false
        var sawGoogleHostWindow = false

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
                    if (pkg == SharedHostAppFilter.GOOGLE_HOST_PACKAGE) {
                        sawGoogleHostWindow = true
                    }
                    val rulePkg = if (!pkg.isNullOrBlank() && pkg != packageName) {
                        SystemGuardPackages.resolveEffectiveRulePackage(pkg, isCompanionBlocked)
                    } else null
                    val candidateGroup = rulePkg?.let { prefs.findActiveGroupForPackage(it, nowMs) }
                    val inDetox = candidateGroup != null && GroupTimerHelper.isDetoxActiveNow(candidateGroup, nowMs)
                    if (rulePkg != null && candidateGroup != null && (inDetox || !prefs.isTemporarilyUnlocked(rulePkg, nowMs))) {
                        val exemptSharedHost = smartExclude &&
                            rulePkg == SharedHostAppFilter.GOOGLE_HOST_PACKAGE &&
                            sharedHostTracker.shouldExemptGoogleHost(rootNode, nowMs, isCompanionBlocked)
                        if (!exemptSharedHost) {
                            matchedRulePackage = rulePkg
                            matchedObservedPackage = pkg
                            break
                        }
                    }
                }
            } catch (t: Throwable) {
                sawNullRootAppWindow = true
                Log.w(TAG, "Bỏ qua lỗi đọc root window id=${window.id}: ${t.message}")
            } finally {
                recycleNodeSafely(rootNode)
            }
        }

        if (matchedRulePackage == null && (sawNullRootAppWindow || appWindowCount == 0)) {
            if (!eventPackage.isNullOrBlank() && eventPackage != packageName) {
                if (eventPackage == SharedHostAppFilter.GOOGLE_HOST_PACKAGE) {
                    sawGoogleHostWindow = true
                }
                val fallbackRulePkg = SystemGuardPackages.resolveEffectiveRulePackage(eventPackage, isCompanionBlocked)
                val fallbackGroup = fallbackRulePkg?.let { prefs.findActiveGroupForPackage(it, nowMs) }
                val inDetox = fallbackGroup != null && GroupTimerHelper.isDetoxActiveNow(fallbackGroup, nowMs)
                if (fallbackRulePkg != null && fallbackGroup != null && (inDetox || !prefs.isTemporarilyUnlocked(fallbackRulePkg, nowMs))) {
                    val exemptSharedHost = smartExclude &&
                        fallbackRulePkg == SharedHostAppFilter.GOOGLE_HOST_PACKAGE &&
                        sharedHostTracker.shouldExemptGoogleHost(null, nowMs, isCompanionBlocked)
                    if (!exemptSharedHost) {
                        matchedRulePackage = fallbackRulePkg
                        matchedObservedPackage = eventPackage
                    }
                }
            }
        }

        sharedHostTracker.clearIfHostNotVisible(sawGoogleHostWindow, nowMs)

        if (matchedRulePackage != null) {
            val activeGroup = prefs.findActiveGroupForPackage(matchedRulePackage, nowMs)
            val label = OverlayDataFactory.resolveAppLabel(this, matchedRulePackage)
            val launchData = OverlayDataFactory.buildLaunchData(prefs, matchedRulePackage, label, nowMs, activeGroup)
            val useFullScreenActivity =
                SystemGuardPackages.isHideOverlaySensitive(matchedObservedPackage) ||
                    SystemGuardPackages.isHideOverlaySensitive(matchedRulePackage)

            if (useFullScreenActivity) {
                if (!launchData.unlockAllowed) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
                val launched = BlockerActivity.launch(this, matchedRulePackage)
                if (launched) {
                    if (launchData.unlockAllowed) {
                        val rulePkgForVerify = matchedRulePackage
                        mainHandler.postDelayed({
                            if (!BlockerActivity.isActive &&
                                prefs.getMonitoringMode() == MonitoringMode.ACCESSIBILITY &&
                                prefs.isBlockingActiveNow()
                            ) {
                                val nowCheck = System.currentTimeMillis()
                                val stillBlocked = prefs.findActiveGroupForPackage(rulePkgForVerify, nowCheck) != null &&
                                    !prefs.isTemporarilyUnlocked(rulePkgForVerify, nowCheck)
                                if (stillBlocked) {
                                    performGlobalAction(GLOBAL_ACTION_HOME)
                                }
                            }
                        }, 300L)
                    }
                    if (lastActivityBlockPkg != matchedRulePackage || nowMs - lastActivityBlockLogMs >= BLOCK_LOG_DEDUPE_MS) {
                        lastActivityBlockPkg = matchedRulePackage
                        lastActivityBlockLogMs = nowMs
                        prefs.recordLogEvent(
                            type = "BLOCK",
                            packageName = matchedRulePackage,
                            label = label,
                            minutes = 0,
                            nowMs = nowMs
                        )
                    }
                    return
                }
                // Nếu không khởi chạy được Activity -> đá thẳng về Home để không lộ trang Thông tin ứng dụng
                performGlobalAction(GLOBAL_ACTION_HOME)
                return
            }

            val shown = overlayBlocker.show(launchData)
            if (shown) {
                prefs.recordLogEvent(
                    type = "BLOCK",
                    packageName = matchedRulePackage,
                    label = label,
                    minutes = 0,
                    nowMs = nowMs
                )
            }
        }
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

        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val currentWindows = try {
            windows ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        val wasFloating = FloatingWindowCloser.hasFloatingWindowForPackage(currentWindows, pkg, screenW, screenH)
        pendingHomeAfterExpand = false
        floatingCloseRetryCount = 0

        if (wasFloating) {
            pendingCloseFloatingPkg = pkg
            pendingCloseFloatingLabel = label.ifBlank { resolveAppLabel(pkg) }
            // Trên ColorOS không có nút ×: mở Lịch sử (Recents) và vuốt bỏ đúng thẻ app để tắt hẳn cửa sổ nổi
            floatingClosePhase = FloatingClosePhase.WAIT_RECENTS_OPEN
            floatingCloseRetryCount = 0
            val openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS)
            if (openedRecents) {
                mainHandler.postDelayed(hideOverlayAfterHomeRunnable, RECENTS_OPEN_WAIT_MS)
                return
            }
            // Dự phòng nếu máy từ chối mở Recents
            floatingClosePhase = FloatingClosePhase.SWIPE_TARGET_CARD
            floatingCloseRetryCount = 1
            mainHandler.postDelayed(hideOverlayAfterHomeRunnable, 120L)
            return
        }

        pendingCloseFloatingPkg = null
        pendingCloseFloatingLabel = null
        floatingClosePhase = FloatingClosePhase.IDLE
        performGlobalAction(GLOBAL_ACTION_HOME)
        mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
    }

    private fun handleOverlayUnlockSession(pkg: String, label: String, minutes: Int) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true

        val nowMs = System.currentTimeMillis()
        val eligibility = OverlayDataFactory.evaluateUnlock(prefs, pkg, nowMs)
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
        sharedHostTracker.reset()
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
        // Khi Trợ năng bị tắt hoặc hệ thống dừng -> tự động chuyển sang Dữ liệu sử dụng nếu có bật dự phòng
        UsageStatsBlockerService.syncState(applicationContext)
    }

    companion object {
        private const val TAG = "AppBlockerService"
        private const val ACTION_WAKEUP_CHECK = "com.coloros.shield.ACTION_WAKEUP_CHECK"
        private const val ALARM_REQUEST_CODE = 2048
        private const val NOTIFICATION_TIMEOUT_MS = 100L
        private const val EVENT_DEBOUNCE_MS = 180L
        private const val HIDE_AFTER_HOME_DELAY_MS = 400L
        private const val RECENTS_OPEN_WAIT_MS = 420L
        private const val RECENTS_RETRY_MS = 280L
        private const val RECENTS_SETTLE_MS = 110L
        private const val RECENTS_AFTER_DISMISS_MS = 380L
        private const val FLOATING_CLOSE_VERIFY_MS = 420L
        private const val FLOATING_EXPAND_WAIT_MS = 280L
        private const val HIDE_AFTER_UNLOCK_DELAY_MS = 120L
        private const val MAX_WAKEUP_DELAY_MS = 6 * 60 * 60_000L
        private const val BLOCK_LOG_DEDUPE_MS = 1500L

        @Volatile
        var isServiceConnected: Boolean = false
            private set
    }
}
