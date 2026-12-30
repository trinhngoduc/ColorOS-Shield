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
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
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

    @Volatile
    private var lastEventAtMs: Long = 0L

    @Volatile
    private var lastEventWasWindowState: Boolean = false

    private val sharedHostTracker = SharedHostAppFilter.SessionTracker()

    private var scanPending = false
    private var isDismissingOverlay = false
    private var lastActivityBlockPkg: String? = null
    private var lastActivityBlockLogMs: Long = 0L
    private var lastOverlayWasFloating: Boolean = false
    private var overlayDismissUsesBack: Boolean = false
    @Volatile
    private var cachedMonitoredInAppPackages: Set<String> = emptySet()
    @Volatile
    private var cachedHasGroupWebRules: Boolean = false
    private var contentCheckPending: Boolean = false
    private var lastContentCheckPkg: String? = null
    private var lastContentCheckScheduleMs: Long = 0L
    private var lastContentActionMs: Long = 0L
    private var lastContentHitKey: String? = null
    private var lastContentHitAtMs: Long = 0L
    private var lastContentToastMs: Long = 0L
    private var lastContentLogKey: String? = null
    private var lastContentLogMs: Long = 0L
    private var lastUninstallGuardCheckMs: Long = 0L
    private var lastUninstallGuardUiMs: Long = 0L

    private fun refreshGroupContentRuleCaches() {
        val groups = prefs.getAppGroups()
        cachedMonitoredInAppPackages = ScheduleHelper.monitoredInAppPackagesFor(groups)
        cachedHasGroupWebRules = groups.any {
            it.blockedWebRules.isNotEmpty() || it.contentRules.hasBuiltInWebEnabled()
        }
    }

    private fun isCandidateContentPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        return pkg in cachedMonitoredInAppPackages ||
            (cachedHasGroupWebRules && pkg in ContentBlocker.ALL_WEB_PACKAGES)
    }

    private val contentCheckRunnable: Runnable = object : Runnable {
        override fun run() {
            contentCheckPending = false
            if (isDismissingOverlay || overlayBlocker.isShowing() || BlockerActivity.isActive) return
            if (!::prefs.isInitialized ||
                prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY ||
                !prefs.isBlockingActiveNow()
            ) {
                return
            }
            val targetPkg = lastContentCheckPkg
            if (!isCandidateContentPackage(targetPkg)) return
            val nowMs = System.currentTimeMillis()
            val sinceLastAction = nowMs - lastContentActionMs
            if (sinceLastAction < CONTENT_ACTION_COOLDOWN_MS) {
                // Không bỏ rơi lượt kiểm tra khi đang trong cooldown (tránh người dùng bấm nhanh 2 lần để lách luật).
                val retryDelay = (CONTENT_ACTION_COOLDOWN_MS - sinceLastAction + 25L).coerceAtLeast(60L)
                contentCheckPending = true
                mainHandler.postDelayed(this, retryDelay)
                return
            }
            val currentWindows = try {
                windows ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }
            checkContentBlockInWindows(currentWindows, nowMs, onlyPackage = targetPkg)
        }
    }

    private val debouncedScanRunnable = Runnable {
        scanPending = false
        if (!isDismissingOverlay && !overlayBlocker.isShowing()) {
            scanAndEnforce(eventPackage = lastEventPackage)
        }
    }

    private val hideOverlayAfterHomeRunnable = Runnable {
        val recheckFloating = lastOverlayWasFloating
        lastOverlayWasFloating = false
        try {
            if (::overlayBlocker.isInitialized) {
                overlayBlocker.hide()
            }
        } finally {
            lastEventPackage = null
            isDismissingOverlay = false
            if (recheckFloating &&
                ::prefs.isInitialized &&
                prefs.getMonitoringMode() == MonitoringMode.ACCESSIBILITY &&
                prefs.isBlockingActiveNow()
            ) {
                scheduleDebouncedScan(FLOATING_RECHECK_DELAY_MS)
            }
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
                if (key == PrefsManager.KEY_APP_GROUPS_JSON) {
                    refreshGroupContentRuleCaches()
                }
                scheduleNextWakeupTimers()
                if (prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY || !prefs.isBlockingActiveNow()) {
                    cancelPendingScan()
                    cancelPendingHide()
                    cancelPendingContentCheck()
                    isDismissingOverlay = false
                    overlayDismissUsesBack = false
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
        refreshGroupContentRuleCaches()
        prefs.registerChangeListener(prefsListener)
        alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager

        overlayBlocker = OverlayBlocker(
            context = this,
            onTurnBackHomeRequested = { pkg, label, isTurnBack ->
                handleOverlayGoHome(pkg, label, isTurnBack)
            },
            onUnlockMinutesRequested = { pkg, label, minutes ->
                handleOverlayUnlockSession(pkg, label, minutes)
            },
            useAccessibilityOverlay = true
        )

        registerWakeupReceiver()

        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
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
        val eventPkg = event.packageName?.toString()
        if (eventPkg == packageName) {
            return
        }

        // Khóa chống gỡ cài đặt phải chạy cả khi đang tạm nghỉ/tắt chặn thường hoặc ngoài lịch giờ.
        if (checkSelfUninstallGuardIfNeeded(event, eventType, eventPkg)) {
            return
        }

        if (prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY || !prefs.isBlockingActiveNow()) {
            return
        }

        // Lọc siêu nhẹ cho TYPE_WINDOW_CONTENT_CHANGED: chỉ chạy khi đúng gói Shorts/Reels/Web đang bật.
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (overlayBlocker.isShowing() || isDismissingOverlay || BlockerActivity.isActive) {
                return
            }
            if (!isCandidateContentPackage(eventPkg)) {
                return
            }
            scheduleContentCheck(eventPkg)
            return
        }

        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        val nowMs = System.currentTimeMillis()
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val eventCls = event.className?.toString()
            sharedHostTracker.onWindowStateEvent(
                eventPackage = eventPkg,
                eventClassName = eventCls,
                nowMs = nowMs,
                isCompanionBlocked = { pkg -> prefs.findActiveGroupForPackage(pkg, nowMs) != null }
            )
            if (!eventPkg.isNullOrBlank() &&
                eventPkg != "com.android.systemui" &&
                eventPkg != "android"
            ) {
                lastEventPackage = eventPkg
                lastEventAtMs = nowMs
                lastEventWasWindowState = true
            }
        }

        if (overlayBlocker.isShowing() || isDismissingOverlay) {
            return
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            !eventPkg.isNullOrBlank() &&
            eventPkg != "com.android.systemui" &&
            eventPkg != "android" &&
            eventPkg != SharedHostAppFilter.GOOGLE_HOST_PACKAGE
        ) {
            // Không để sự kiện TYPE_WINDOWS_CHANGED ngầm từ Google ghi đè app đang mở (như Camera).
            lastEventPackage = eventPkg
            lastEventAtMs = nowMs
            lastEventWasWindowState = false
        }

        scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
    }

    private fun getScreenSizePx(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        return if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun scanAndEnforce(eventPackage: String?) {
        if (prefs.getMonitoringMode() != MonitoringMode.ACCESSIBILITY ||
            !prefs.isBlockingActiveNow() ||
            overlayBlocker.isShowing() ||
            isDismissingOverlay
        ) {
            return
        }

        val appGroups = prefs.getAppGroups()
        val hasAppRules = appGroups.isNotEmpty() || prefs.getBlockedPackages().isNotEmpty()
        val hasContentRules = cachedMonitoredInAppPackages.isNotEmpty() || cachedHasGroupWebRules
        if (!hasAppRules && !hasContentRules) {
            return
        }

        val nowMs = System.currentTimeMillis()
        val currentWindows: List<AccessibilityWindowInfo> = try {
            windows ?: emptyList()
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể lấy danh sách windows: ${t.message}")
            emptyList()
        }

        val (screenW, screenH) = getScreenSizePx()
        val windowBounds = Rect()
        val smartExclude = prefs.isSmartExcludeSubAppsEnabled()
        val isCompanionBlocked: (String) -> Boolean = { p -> prefs.findActiveGroupForPackage(p, nowMs) != null }
        var systemShadeCovering = false

        // Ưu tiên phát hiện thanh thông báo / trung tâm điều khiển / màn khóa đang phủ màn hình
        // để không bao giờ bật bảng chặn đè lên khi người dùng kéo thông báo xuống.
        for (window in currentWindows) {
            if (window.type == AccessibilityWindowInfo.TYPE_SYSTEM) {
                var sysRoot: AccessibilityNodeInfo? = null
                try {
                    sysRoot = window.root
                    val sysPkg = sysRoot?.packageName?.toString()
                    window.getBoundsInScreen(windowBounds)
                    if (WindowVisibilityGuard.isSystemShadeCoveringScreen(
                            isSystemWindow = true,
                            packageName = sysPkg,
                            left = windowBounds.left,
                            top = windowBounds.top,
                            right = windowBounds.right,
                            bottom = windowBounds.bottom,
                            screenWidth = screenW,
                            screenHeight = screenH
                        )
                    ) {
                        systemShadeCovering = true
                        break
                    }
                } catch (_: Throwable) {
                    // Bỏ qua lỗi đọc cửa sổ hệ thống tạm thời.
                } finally {
                    recycleNodeSafely(sysRoot)
                }
            }
        }
        if (systemShadeCovering) {
            return
        }

        data class WindowCandidate(
            val windowId: Int,
            val layer: Int,
            val rulePkg: String,
            val observedPkg: String,
            val isFloating: Boolean,
            val isFullScreenBounds: Boolean,
            val isActiveOrFocused: Boolean,
            val strictNow: Boolean,
            val unlockedNow: Boolean
        )

        val candidates = ArrayList<WindowCandidate>(4)
        val visibleFullScreenWindows = ArrayList<WindowVisibilityGuard.VisibleFullScreenWindow>(6)
        val googleHostWindows = ArrayList<WindowVisibilityGuard.VisibleFullScreenWindow>(2)
        var sawGoogleFloatingWindow = false
        var matchedRulePackage: String? = null
        var matchedObservedPackage: String? = null
        var matchedIsFloating = false
        var appWindowCount = 0
        var sawNullRootAppWindow = false

        for (window in currentWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                continue
            }
            appWindowCount++

            window.getBoundsInScreen(windowBounds)
            val meaningfullyVisible = WindowVisibilityGuard.isWindowMeaningfullyVisible(
                windowBounds.left, windowBounds.top, windowBounds.right, windowBounds.bottom,
                screenW, screenH
            )
            if (!meaningfullyVisible) {
                // Bỏ qua cửa sổ ẩn/ngoài mép (ví dụ màn Google Discover -1 của ColorOS nằm ngoài màn hình).
                continue
            }
            val isFloating = FloatingWindowCloser.isLikelyFloatingWindowBounds(
                windowBounds.left, windowBounds.top, windowBounds.right, windowBounds.bottom,
                screenW, screenH
            )
            val isFullScreenBounds = WindowVisibilityGuard.isLikelyFullScreenBounds(
                windowBounds.left, windowBounds.top, windowBounds.right, windowBounds.bottom,
                screenW, screenH
            )
            val isActiveOrFocused = window.isActive || window.isFocused
            val winId = window.id
            val winLayer = window.layer

            var rootNode: AccessibilityNodeInfo? = null
            try {
                rootNode = window.root
                val pkg = rootNode?.packageName?.toString()
                if (!isFloating && pkg != packageName) {
                    // Ghi nhận CẢ cửa sổ có root == null (như Camera của ColorOS) để không bị Google ngầm lọt qua!
                    visibleFullScreenWindows.add(
                        WindowVisibilityGuard.VisibleFullScreenWindow(
                            windowId = winId,
                            layer = winLayer,
                            packageName = pkg?.takeIf { it.isNotBlank() },
                            isActiveOrFocused = isActiveOrFocused
                        )
                    )
                }
                if (rootNode == null) {
                    sawNullRootAppWindow = true
                } else if (!pkg.isNullOrBlank() && pkg != packageName) {
                    if (pkg == SharedHostAppFilter.GOOGLE_HOST_PACKAGE) {
                        if (isFloating) {
                            sawGoogleFloatingWindow = true
                        } else {
                            googleHostWindows.add(
                                WindowVisibilityGuard.VisibleFullScreenWindow(
                                    windowId = winId,
                                    layer = winLayer,
                                    packageName = pkg,
                                    isActiveOrFocused = isActiveOrFocused
                                )
                            )
                        }
                    }
                    val rulePkg = SystemGuardPackages.resolveEffectiveRulePackage(pkg, isCompanionBlocked)
                    val candidateGroup = rulePkg?.let { prefs.findActiveGroupForPackage(it, nowMs) }
                    val strictNow = candidateGroup != null && ScheduleHelper.isGroupStrictEnforcedNow(candidateGroup, nowMs)
                    val unlockedNow = rulePkg != null && prefs.isTemporarilyUnlocked(rulePkg, nowMs)
                    val exemptSharedHost = rulePkg != null &&
                        candidateGroup != null &&
                        (strictNow || !unlockedNow) &&
                        smartExclude &&
                        rulePkg == SharedHostAppFilter.GOOGLE_HOST_PACKAGE &&
                        sharedHostTracker.shouldExemptGoogleHost(rootNode, nowMs, isCompanionBlocked)

                    if (rulePkg != null && candidateGroup != null && (strictNow || !unlockedNow) && !exemptSharedHost) {
                        candidates.add(
                            WindowCandidate(
                                windowId = winId,
                                layer = winLayer,
                                rulePkg = rulePkg,
                                observedPkg = pkg,
                                isFloating = isFloating,
                                isFullScreenBounds = isFullScreenBounds,
                                isActiveOrFocused = isActiveOrFocused,
                                strictNow = strictNow,
                                unlockedNow = unlockedNow
                            )
                        )
                    }
                }
            } catch (t: Throwable) {
                sawNullRootAppWindow = true
                if (!isFloating) {
                    visibleFullScreenWindows.add(
                        WindowVisibilityGuard.VisibleFullScreenWindow(
                            windowId = winId,
                            layer = winLayer,
                            packageName = null,
                            isActiveOrFocused = isActiveOrFocused
                        )
                    )
                }
                Log.w(TAG, "Bỏ qua lỗi đọc root window id=${winId}: ${t.message}")
            } finally {
                recycleNodeSafely(rootNode)
            }
        }

        val eventAgeMs = if (lastEventAtMs > 0L) (nowMs - lastEventAtMs).coerceAtLeast(0L) else Long.MAX_VALUE
        val hasAnyActiveFullScreenWindow = visibleFullScreenWindows.any { it.isActiveOrFocused }

        for (candidate in candidates) {
            if (WindowVisibilityGuard.isFullScreenWindowCovered(
                    candidateWindowId = candidate.windowId,
                    candidateLayer = candidate.layer,
                    candidatePackage = candidate.observedPkg,
                    candidateIsFloating = candidate.isFloating,
                    candidateIsActiveOrFocused = candidate.isActiveOrFocused,
                    allVisibleFullScreenWindows = visibleFullScreenWindows
                )
            ) {
                continue
            }
            val hasOtherVisibleFullScreen = visibleFullScreenWindows.any {
                it.windowId != candidate.windowId &&
                    (it.packageName == null || it.packageName != candidate.observedPkg)
            }
            if (WindowVisibilityGuard.shouldSkipInactiveGoogleWindow(
                    observedPackage = candidate.observedPkg,
                    isFloating = candidate.isFloating,
                    isActiveOrFocused = candidate.isActiveOrFocused,
                    isFullScreenBounds = candidate.isFullScreenBounds,
                    lastWindowStatePackage = if (lastEventWasWindowState) lastEventPackage else null,
                    lastWindowStateAgeMs = eventAgeMs,
                    hasOtherVisibleFullScreenWindow = hasOtherVisibleFullScreen
                )
            ) {
                continue
            }
            if (candidate.strictNow && candidate.unlockedNow) {
                prefs.revokeTimedSession(candidate.rulePkg, nowMs)
            }
            // Ưu tiên xử lý cửa sổ nổi trước (vì nó vẽ đè được lên cả BlockerActivity).
            if (matchedRulePackage == null || (candidate.isFloating && !matchedIsFloating)) {
                matchedRulePackage = candidate.rulePkg
                matchedObservedPackage = candidate.observedPkg
                matchedIsFloating = candidate.isFloating
                if (matchedIsFloating) break
            }
        }

        // Nếu BlockerActivity đang phủ toàn màn hình và KHÔNG có cửa sổ nổi bị chặn nào đè lên -> bỏ qua để tránh chớp.
        if (BlockerActivity.isActive && !matchedIsFloating) {
            return
        }

        var sawGoogleHostWindow = sawGoogleFloatingWindow || googleHostWindows.any { gw ->
            !WindowVisibilityGuard.isFullScreenWindowCovered(
                candidateWindowId = gw.windowId,
                candidateLayer = gw.layer,
                candidatePackage = gw.packageName,
                candidateIsFloating = false,
                candidateIsActiveOrFocused = gw.isActiveOrFocused,
                allVisibleFullScreenWindows = visibleFullScreenWindows
            )
        }

        val hasVisibleOtherFullScreen = visibleFullScreenWindows.any { it.packageName != eventPackage }
        if (matchedRulePackage == null &&
            !BlockerActivity.isActive &&
            (sawNullRootAppWindow || appWindowCount == 0) &&
            WindowVisibilityGuard.shouldAllowFallbackForPackage(
                fallbackPackage = eventPackage,
                eventWasWindowState = lastEventWasWindowState,
                eventAgeMs = eventAgeMs,
                hasOtherVisibleFullScreenWindow = hasVisibleOtherFullScreen,
                hasActiveOrFocusedFullScreenWindow = hasAnyActiveFullScreenWindow
            )
        ) {
            if (!eventPackage.isNullOrBlank() && eventPackage != packageName) {
                if (eventPackage == SharedHostAppFilter.GOOGLE_HOST_PACKAGE) {
                    sawGoogleHostWindow = true
                }
                val fallbackRulePkg = SystemGuardPackages.resolveEffectiveRulePackage(eventPackage, isCompanionBlocked)
                val fallbackGroup = fallbackRulePkg?.let { prefs.findActiveGroupForPackage(it, nowMs) }
                val strictNow = fallbackGroup != null && ScheduleHelper.isGroupStrictEnforcedNow(fallbackGroup, nowMs)
                val unlockedNow = fallbackRulePkg != null && prefs.isTemporarilyUnlocked(fallbackRulePkg, nowMs)
                if (fallbackRulePkg != null && fallbackGroup != null && (strictNow || !unlockedNow)) {
                    val exemptSharedHost = smartExclude &&
                        fallbackRulePkg == SharedHostAppFilter.GOOGLE_HOST_PACKAGE &&
                        sharedHostTracker.shouldExemptGoogleHost(null, nowMs, isCompanionBlocked)
                    if (!exemptSharedHost) {
                        if (strictNow && unlockedNow) {
                            prefs.revokeTimedSession(fallbackRulePkg, nowMs)
                        }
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
            val baseLaunchData = OverlayDataFactory.buildLaunchData(prefs, matchedRulePackage, label, nowMs, activeGroup)
            val launchData = if (matchedIsFloating) {
                baseLaunchData.copy(floatingWindowNote = getString(R.string.overlay_floating_close_manual_note))
            } else {
                baseLaunchData
            }
            val useFullScreenActivity =
                SystemGuardPackages.isHideOverlaySensitive(matchedObservedPackage) ||
                    SystemGuardPackages.isHideOverlaySensitive(matchedRulePackage)

            // CỬA SỔ NỔI: bỏ qua việc tự đóng/thu gọn (ColorOS không cho thao tác ổn định),
            // chỉ bật lớp phủ TYPE_ACCESSIBILITY_OVERLAY che kín toàn màn hình (không bị ẩn bởi HIDE_OVERLAY_WINDOWS).
            if (matchedIsFloating) {
                val shown = overlayBlocker.show(launchData)
                if (shown) {
                    lastOverlayWasFloating = true
                    prefs.recordLogEvent(
                        type = "BLOCK",
                        packageName = matchedRulePackage,
                        label = label,
                        minutes = 0,
                        nowMs = nowMs
                    )
                } else if (useFullScreenActivity) {
                    BlockerActivity.launch(this, matchedRulePackage)
                }
                return
            }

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
                                val activeGroupCheck = prefs.findActiveGroupForPackage(rulePkgForVerify, nowCheck)
                                val strictCheck = activeGroupCheck != null &&
                                    ScheduleHelper.isGroupStrictEnforcedNow(activeGroupCheck, nowCheck)
                                val stillBlocked = activeGroupCheck != null &&
                                    (strictCheck || !prefs.isTemporarilyUnlocked(rulePkgForVerify, nowCheck))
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
                lastOverlayWasFloating = false
                overlayDismissUsesBack = false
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

        if (!BlockerActivity.isActive && (cachedMonitoredInAppPackages.isNotEmpty() || cachedHasGroupWebRules)) {
            checkContentBlockInWindows(currentWindows, nowMs)
        }
    }

    private fun checkContentBlockInWindows(
        currentWindows: List<AccessibilityWindowInfo>,
        nowMs: Long,
        onlyPackage: String? = null
    ): Boolean {
        if (nowMs - lastContentActionMs < CONTENT_ACTION_COOLDOWN_MS) return false
        val groupsSnapshot = prefs.getAppGroups()
        if (groupsSnapshot.isEmpty()) return false
        val effectiveConfig = ScheduleHelper.buildEffectiveContentConfig(groupsSnapshot, nowMs)
        val groupWebActive = groupsSnapshot.any {
            it.blockedWebRules.isNotEmpty() || it.contentRules.hasBuiltInWebEnabled()
        }
        if (!effectiveConfig.hasInAppEnabled() && !groupWebActive) return false

        val matchedWebActionByRule = mutableMapOf<String, ContentBlockAction>()
        val groupWebMatcher: ((String, String) -> ContentBlockHit?)? = if (groupWebActive) {
            val matcher: (String, String) -> ContentBlockHit? = { host, path ->
                val match = ScheduleHelper.findEffectiveActiveGroupForWebRule(groupsSnapshot, host, path, nowMs)
                if (match != null) {
                    val (group, rule) = match
                    val ruleKey = "group_web:${group.id}:$rule"
                    matchedWebActionByRule[ruleKey] = group.contentRules.action
                    ContentBlockHit(
                        ruleKey = ruleKey,
                        displayTitle = rule,
                        isWeb = true,
                        detail = host,
                        groupName = group.name,
                        isStrict = ScheduleHelper.isGroupStrictEnforcedNow(group, nowMs)
                    )
                } else {
                    null
                }
            }
            matcher
        } else {
            null
        }

        val (screenW, screenH) = getScreenSizePx()
        for (window in currentWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            var rootNode: AccessibilityNodeInfo? = null
            try {
                rootNode = window.root ?: continue
                val pkg = rootNode.packageName?.toString() ?: continue
                if (pkg == packageName) continue
                if (onlyPackage != null && pkg != onlyPackage) continue
                if (!ContentBlocker.isMonitoredPackage(pkg, effectiveConfig, groupWebActive)) continue
                val hit = ContentBlocker.inspectWindow(
                    pkg = pkg,
                    root = rootNode,
                    config = effectiveConfig,
                    screenWidthPx = screenW,
                    screenHeightPx = screenH,
                    groupWebMatcher = groupWebMatcher
                )
                if (hit != null) {
                    if (hit.isWeb) {
                        val action = matchedWebActionByRule[hit.ruleKey] ?: ContentBlockAction.BACK
                        handleContentBlockHit(pkg, hit, action, nowMs, rootNode, screenH)
                        return true
                    }
                    val matchedGroup = ScheduleHelper.findEffectiveActiveGroupForContentRule(
                        groups = groupsSnapshot,
                        ruleKey = hit.ruleKey,
                        nowMs = nowMs
                    ) ?: continue
                    val enrichedHit = hit.copy(
                        groupName = matchedGroup.name,
                        isStrict = ScheduleHelper.isGroupStrictEnforcedNow(matchedGroup, nowMs)
                    )
                    handleContentBlockHit(pkg, enrichedHit, matchedGroup.contentRules.action, nowMs, rootNode, screenH)
                    return true
                }
            } catch (_: Throwable) {
                // Ignore transient window read errors.
            } finally {
                recycleNodeSafely(rootNode)
            }
        }
        return false
    }

    private fun handleContentBlockHit(
        pkg: String,
        hit: ContentBlockHit,
        action: ContentBlockAction,
        nowMs: Long,
        rootNode: AccessibilityNodeInfo?,
        screenHeightPx: Int
    ) {
        lastContentActionMs = nowMs

        if (lastContentLogKey != hit.ruleKey || nowMs - lastContentLogMs >= BLOCK_LOG_DEDUPE_MS) {
            lastContentLogKey = hit.ruleKey
            lastContentLogMs = nowMs
            prefs.recordLogEvent(
                type = "BLOCK",
                packageName = pkg,
                label = hit.displayTitle,
                minutes = 0,
                nowMs = nowMs
            )
        }

        // Luôn tôn trọng đúng lựa chọn "Tự bấm Back" / "Hiện màn che" đã cài trong nhóm,
        // kể cả khi nhóm đang ở giờ khóa cứng, chế độ Chặn cứng hoặc Detox.
        val useOverlay = action == ContentBlockAction.OVERLAY
        if (useOverlay) {
            val statusText = when {
                hit.isWeb && hit.groupName.isNotBlank() ->
                    getString(R.string.content_block_overlay_group_web_status, hit.groupName, hit.detail)
                hit.isWeb ->
                    getString(R.string.content_block_overlay_web_status, hit.detail)
                hit.groupName.isNotBlank() ->
                    getString(R.string.content_block_overlay_group_app_status, hit.groupName, hit.displayTitle)
                else ->
                    getString(R.string.content_block_overlay_app_status, hit.displayTitle)
            }
            val badgeText = when {
                hit.groupName.isNotBlank() ->
                    getString(R.string.overlay_group_badge, hit.groupName)
                hit.isWeb ->
                    getString(R.string.content_block_badge_web)
                else ->
                    getString(R.string.content_block_badge_shorts)
            }
            val launchData = OverlayLaunchData(
                packageName = pkg,
                appLabel = hit.displayTitle,
                pauseSeconds = 0,
                opensToday = 0,
                maxDailyOpens = 0,
                minutesUsedToday = 0,
                maxDailyMinutes = 0,
                maxGrantableMinutes = 0,
                unlockAllowed = false,
                statusMessage = statusText,
                promptText = getString(
                    if (hit.isWeb) R.string.content_block_overlay_web_prompt
                    else R.string.content_block_overlay_app_prompt
                ),
                turnBacksToday = prefs.getTodayTurnBacks(),
                isPreviewMode = false,
                groupName = badgeText,
                showDailyQuota = false
            )
            if (overlayBlocker.show(launchData)) {
                lastOverlayWasFloating = false
                overlayDismissUsesBack = !hit.isWeb
                return
            }
        }

        // Với Pure Tuber Shorts / Shopee Video / Facebook Reels: ưu tiên quay về tab Trang chủ/Bảng tin trong app thay vì thoát app.
        if (hit.ruleKey == "app:pure_tuber_shorts" ||
            hit.ruleKey == "app:shopee_video" ||
            hit.ruleKey == "app:facebook_reels"
        ) {
            val wentToHomeTab = if (hit.ruleKey == "app:facebook_reels") {
                ContentBlocker.clickFacebookHomeTab(rootNode, screenHeightPx)
            } else {
                ContentBlocker.clickBottomHomeTab(rootNode, screenHeightPx)
            }
            if (!wentToHomeTab) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            lastContentHitKey = hit.ruleKey
            lastContentHitAtMs = nowMs
            if (nowMs - lastContentToastMs >= CONTENT_TOAST_COOLDOWN_MS) {
                lastContentToastMs = nowMs
                val toastMsg = if (hit.groupName.isNotBlank()) {
                    getString(R.string.content_block_toast_group_back, hit.groupName, hit.displayTitle)
                } else {
                    getString(R.string.content_block_toast_back, hit.displayTitle)
                }
                Toast.makeText(applicationContext, toastMsg, Toast.LENGTH_SHORT).show()
            }
            schedulePostActionContentRecheck(pkg)
            return
        }

        // Mặc định (hoặc dự phòng nếu lớp phủ lỗi): tự bấm Quay lại; riêng web bị kẹt vòng lặp redirect -> thoát về Home.
        val stuckOnSameWeb = hit.isWeb &&
            lastContentHitKey == hit.ruleKey &&
            (nowMs - lastContentHitAtMs) in 0L..WEB_STUCK_WINDOW_MS
        lastContentHitKey = hit.ruleKey
        lastContentHitAtMs = nowMs
        performGlobalAction(if (stuckOnSameWeb) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)

        if (nowMs - lastContentToastMs >= CONTENT_TOAST_COOLDOWN_MS) {
            lastContentToastMs = nowMs
            val msg = when {
                stuckOnSameWeb && hit.groupName.isNotBlank() ->
                    getString(R.string.content_block_toast_group_home, hit.groupName, hit.displayTitle)
                stuckOnSameWeb ->
                    getString(R.string.content_block_toast_home, hit.displayTitle)
                hit.groupName.isNotBlank() ->
                    getString(R.string.content_block_toast_group_back, hit.groupName, hit.displayTitle)
                else ->
                    getString(R.string.content_block_toast_back, hit.displayTitle)
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
        if (!stuckOnSameWeb) {
            schedulePostActionContentRecheck(pkg)
        }
    }

    private fun getActiveDetoxRemainingMs(nowMs: Long): Long {
        var maxRemaining = 0L
        for (group in prefs.getAppGroups()) {
            if (GroupTimerHelper.isDetoxActiveNow(group, nowMs)) {
                val rem = (group.detoxUntilMs - nowMs).coerceAtLeast(0L)
                if (rem > maxRemaining) maxRemaining = rem
            }
        }
        return maxRemaining
    }

    private fun checkSelfUninstallGuardIfNeeded(
        event: AccessibilityEvent,
        eventType: Int,
        eventPkg: String?
    ): Boolean {
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return false
        }
        if (BlockerActivity.isActive) return false

        val nowMs = System.currentTimeMillis()
        val guardEnabled = prefs.isUninstallGuardEnabled()
        val detoxRemainingMs = getActiveDetoxRemainingMs(nowMs)
        val detoxActive = detoxRemainingMs > 0L
        if (!guardEnabled && !detoxActive) return false

        val isEventCandidate = UninstallGuardHelper.isUninstallGuardCandidate(eventPkg)
        if (!isEventCandidate && eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return false
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            nowMs - lastUninstallGuardCheckMs < UNINSTALL_GUARD_CONTENT_THROTTLE_MS
        ) {
            return false
        }
        lastUninstallGuardCheckMs = nowMs

        val appName = getString(R.string.app_name)
        var matchedAction: UninstallGuardHelper.SelfGuardAction? = null

        val currentWindows = try {
            windows ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }

        for (window in currentWindows) {
            var rootNode: AccessibilityNodeInfo? = null
            try {
                rootNode = window.root ?: continue
                val winPkg = rootNode.packageName?.toString()
                if (winPkg == packageName || !UninstallGuardHelper.isUninstallGuardCandidate(winPkg)) {
                    continue
                }
                val collected = ArrayList<String>(24)
                collectNodeTexts(rootNode, collected, maxNodes = 120, depth = 0, maxDepth = 12)
                if (winPkg == eventPkg) {
                    event.text?.forEach { cs ->
                        val t = cs?.toString()?.trim()
                        if (!t.isNullOrEmpty()) collected.add(t)
                    }
                    val desc = event.contentDescription?.toString()?.trim()
                    if (!desc.isNullOrEmpty()) collected.add(desc)
                }
                val detected = UninstallGuardHelper.detectSelfGuardAction(
                    packageName = winPkg,
                    ownPackageName = packageName,
                    appName = appName,
                    windowTexts = collected,
                    detoxActive = detoxActive
                )
                if (detected != null) {
                    matchedAction = detected
                    break
                }
            } catch (_: Throwable) {
                // Bỏ qua lỗi đọc node tạm thời.
            } finally {
                recycleNodeSafely(rootNode)
            }
        }

        if (matchedAction == null && isEventCandidate) {
            val eventTexts = ArrayList<String>(8)
            event.text?.forEach { cs ->
                val t = cs?.toString()?.trim()
                if (!t.isNullOrEmpty()) eventTexts.add(t)
            }
            val desc = event.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty()) eventTexts.add(desc)
            matchedAction = UninstallGuardHelper.detectSelfGuardAction(
                packageName = eventPkg,
                ownPackageName = packageName,
                appName = appName,
                windowTexts = eventTexts,
                detoxActive = detoxActive
            )
        }

        val action = matchedAction ?: return false

        // Cách 2: Đang Detox khóa cứng -> luôn đá khỏi App Info / Trợ năng của chính app (không mở bằng 7 lần thử).
        if (action == UninstallGuardHelper.SelfGuardAction.DETOX_APP_INFO_LOCK) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (nowMs - lastUninstallGuardUiMs >= UNINSTALL_GUARD_UI_COOLDOWN_MS) {
                lastUninstallGuardUiMs = nowMs
                prefs.recordLogEvent(
                    type = "FRICTION",
                    packageName = packageName,
                    label = "Detox khóa cài đặt ColorOS Shield",
                    minutes = 0,
                    nowMs = nowMs
                )
                BlockerActivity.launchUninstallGuard(
                    context = this,
                    attemptCount = UninstallGuardHelper.REQUIRED_ATTEMPTS,
                    requiredCount = UninstallGuardHelper.REQUIRED_ATTEMPTS,
                    remainingWindowMs = detoxRemainingMs,
                    guardType = action.guardType,
                    detoxRemainingMs = detoxRemainingMs
                )
            }
            return true
        }

        // Cách 1 (Gỡ cài đặt / Buộc dừng / Tắt Trợ năng): theo công tắc khóa 7 lần / 15 phút.
        if (!guardEnabled || prefs.isUninstallUnlockedNow(nowMs)) return false

        val actionLabel = when (action) {
            UninstallGuardHelper.SelfGuardAction.FORCE_STOP_CONFIRM -> "Chặn buộc dừng"
            UninstallGuardHelper.SelfGuardAction.ACCESSIBILITY_DISABLE_CONFIRM -> "Chặn tắt Trợ năng"
            else -> "Chặn gỡ cài đặt"
        }

        val eval = prefs.recordUninstallAttempt(nowMs)
        if (eval.unlockedNow) {
            if (eval.counted) {
                prefs.recordLogEvent(
                    type = "FRICTION",
                    packageName = packageName,
                    label = "Mở khóa bảo vệ hệ thống (${UninstallGuardHelper.REQUIRED_ATTEMPTS}/${UninstallGuardHelper.REQUIRED_ATTEMPTS})",
                    minutes = 5,
                    nowMs = nowMs
                )
                Toast.makeText(
                    applicationContext,
                    getString(R.string.uninstall_guard_toast_unlocked),
                    Toast.LENGTH_LONG
                ).show()
            }
            return false
        }

        performGlobalAction(GLOBAL_ACTION_BACK)
        if (eval.counted) {
            prefs.recordLogEvent(
                type = "FRICTION",
                packageName = packageName,
                label = "$actionLabel (${eval.attemptCount}/${UninstallGuardHelper.REQUIRED_ATTEMPTS})",
                minutes = 0,
                nowMs = nowMs
            )
        }
        if (eval.counted || nowMs - lastUninstallGuardUiMs >= UNINSTALL_GUARD_UI_COOLDOWN_MS) {
            lastUninstallGuardUiMs = nowMs
            BlockerActivity.launchUninstallGuard(
                context = this,
                attemptCount = eval.attemptCount.coerceAtLeast(1),
                requiredCount = UninstallGuardHelper.REQUIRED_ATTEMPTS,
                remainingWindowMs = eval.remainingWindowMs,
                guardType = action.guardType
            )
        }
        return true
    }

    private fun collectNodeTexts(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        maxNodes: Int,
        depth: Int,
        maxDepth: Int
    ) {
        if (node == null || out.size >= maxNodes || depth > maxDepth) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) {
            out.add(text)
        }
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && desc != text) {
            out.add(desc)
        }
        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (out.size >= maxNodes) break
            var child: AccessibilityNodeInfo? = null
            try {
                child = node.getChild(i)
                if (child != null) {
                    collectNodeTexts(child, out, maxNodes, depth + 1, maxDepth)
                }
            } catch (_: Throwable) {
                // Ignore detached child node.
            } finally {
                recycleNodeSafely(child)
            }
        }
    }

    private fun scheduleContentCheck(pkg: String?) {
        if (pkg.isNullOrBlank()) return
        val nowMs = System.currentTimeMillis()
        lastContentCheckPkg = pkg
        if (contentCheckPending) return
        val elapsed = nowMs - lastContentCheckScheduleMs
        val delay = (CONTENT_CHECK_THROTTLE_MS - elapsed).coerceAtLeast(60L)
        contentCheckPending = true
        lastContentCheckScheduleMs = nowMs
        mainHandler.postDelayed(contentCheckRunnable, delay)
    }

    private fun schedulePostActionContentRecheck(pkg: String) {
        if (pkg.isBlank()) return
        lastContentCheckPkg = pkg
        mainHandler.removeCallbacks(contentCheckRunnable)
        contentCheckPending = true
        lastContentCheckScheduleMs = System.currentTimeMillis()
        mainHandler.postDelayed(contentCheckRunnable, CONTENT_ACTION_COOLDOWN_MS + 40L)
    }

    private fun cancelPendingContentCheck() {
        if (contentCheckPending) {
            mainHandler.removeCallbacks(contentCheckRunnable)
            contentCheckPending = false
        }
    }

    private fun handleOverlayGoHome(pkg: String, label: String, countAsTurnBack: Boolean) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true

        val dismissWithBack = overlayDismissUsesBack
        overlayDismissUsesBack = false

        if (countAsTurnBack) {
            prefs.recordTurnBack(pkg, label)
        }

        cancelPendingScan()
        cancelPendingHide()
        cancelPendingContentCheck()
        lastEventPackage = null

        if (dismissWithBack) {
            lastContentActionMs = System.currentTimeMillis()
            performGlobalAction(GLOBAL_ACTION_BACK)
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
    }

    private fun handleOverlayUnlockSession(pkg: String, label: String, minutes: Int) {
        if (isDismissingOverlay) return
        isDismissingOverlay = true

        val nowMs = System.currentTimeMillis()
        val eligibility = OverlayDataFactory.evaluateUnlock(prefs, pkg, nowMs)
        if (!eligibility.allowed) {
            overlayDismissUsesBack = false
            cancelPendingScan()
            cancelPendingHide()
            cancelPendingContentCheck()
            performGlobalAction(GLOBAL_ACTION_HOME)
            mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
            return
        }

        val safeMinutes = ScreenZenLogic.clampSessionMinutes(minutes, eligibility.maxGrantableMinutes) ?: 1
        prefs.grantTimedSession(pkg, label, safeMinutes, nowMs)

        lastOverlayWasFloating = false
        overlayDismissUsesBack = false
        cancelPendingScan()
        cancelPendingHide()
        cancelPendingContentCheck()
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
        cancelPendingContentCheck()
        isDismissingOverlay = false
        overlayDismissUsesBack = false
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
        lastOverlayWasFloating = false
        overlayDismissUsesBack = false
        cancelPendingScan()
        cancelPendingHide()
        cancelPendingContentCheck()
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
        private const val HIDE_AFTER_UNLOCK_DELAY_MS = 120L
        private const val MAX_WAKEUP_DELAY_MS = 6 * 60 * 60_000L
        private const val BLOCK_LOG_DEDUPE_MS = 1500L
        private const val FLOATING_RECHECK_DELAY_MS = 350L
        private const val CONTENT_CHECK_THROTTLE_MS = 220L
        private const val CONTENT_ACTION_COOLDOWN_MS = 380L
        private const val CONTENT_TOAST_COOLDOWN_MS = 2200L
        private const val WEB_STUCK_WINDOW_MS = 1600L
        private const val UNINSTALL_GUARD_CONTENT_THROTTLE_MS = 250L
        private const val UNINSTALL_GUARD_UI_COOLDOWN_MS = 1500L

        @Volatile
        var isServiceConnected: Boolean = false
            private set
    }
}
