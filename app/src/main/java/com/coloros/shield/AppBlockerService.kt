package com.coloros.shield

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Dịch vụ Trợ năng chuyên biệt cho ColorOS 16 (Oppo) — phiên bản chống chớp tắt Overlay.
 *
 * 3 nguyên tắc cốt lõi:
 * 1. Chống vòng lặp vô hạn: bỏ qua ngay mọi sự kiện phát sinh từ chính packageName
 *    của ứng dụng này; khi Overlay đang mở thì KHÔNG tự ẩn ở lần quét kế tiếp.
 *    Chỉ ẩn Overlay khi người dùng chủ động bấm nút "Về màn hình chính / Đóng"
 *    (gọi GLOBAL_ACTION_HOME trước rồi mới ẩn Overlay sau 400ms).
 * 2. Không gọi addView()/updateViewLayout() đè lên khi Overlay đã đang hiển thị.
 * 3. Debounce tối thiểu 180ms cho typeWindowStateChanged | typeWindowsChanged và
 *    xử lý an toàn khi window.root == null (PiP, game, video toàn màn hình).
 */
class AppBlockerService : AccessibilityService() {

    private lateinit var prefs: PrefsManager
    private lateinit var overlayBlocker: OverlayBlocker
    private val mainHandler = Handler(Looper.getMainLooper())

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

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PrefsManager.KEY_BLOCKING_ENABLED ||
            key == PrefsManager.KEY_BLOCKED_PACKAGES ||
            key == PrefsManager.KEY_PAUSED_UNTIL_MS ||
            key == PrefsManager.KEY_SCHEDULE_ENABLED ||
            key == PrefsManager.KEY_SCHEDULE_START_HOUR ||
            key == PrefsManager.KEY_SCHEDULE_START_MINUTE ||
            key == PrefsManager.KEY_SCHEDULE_END_HOUR ||
            key == PrefsManager.KEY_SCHEDULE_END_MINUTE ||
            key == PrefsManager.KEY_SCHEDULE_DAYS
        ) {
            mainHandler.post {
                schedulePauseExpirationIfNeeded()
                if (!prefs.isBlockingActiveNow()) {
                    // Người dùng tắt chế độ chặn chung, bật tạm nghỉ hoặc đang ngoài khung giờ.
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

    private val resumeAfterPauseRunnable = Runnable {
        if (prefs.isBlockingActiveNow() && !overlayBlocker.isShowing() && !isDismissingOverlay) {
            scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = PrefsManager.getInstance(applicationContext)
        prefs.registerChangeListener(prefsListener)

        overlayBlocker = OverlayBlocker(
            context = this,
            onGoHomeRequested = { handleOverlayGoHome() }
        )

        // Củng cố cờ trực tiếp trong code phòng ROM ghi đè hoặc cache XML cũ.
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED
        info.flags = info.flags or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.notificationTimeout = NOTIFICATION_TIMEOUT_MS
        serviceInfo = info

        isServiceConnected = true
        Log.i(TAG, "AppBlockerService đã kết nối (debounce=${EVENT_DEBOUNCE_MS}ms).")

        schedulePauseExpirationIfNeeded()
        if (prefs.isBlockingActiveNow()) {
            scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::prefs.isInitialized || !::overlayBlocker.isInitialized) return

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        // Nguyên tắc 1: Bỏ qua ngay sự kiện phát sinh từ chính ColorOS Shield
        // để tránh vòng lặp vô hạn (addView() của Overlay tự kích hoạt sự kiện).
        val eventPkg = event.packageName?.toString()
        if (eventPkg == packageName) {
            return
        }

        if (!prefs.isBlockingActiveNow()) {
            return
        }

        // Nguyên tắc 1 & 2: Khi Overlay đang mở hoặc đang chờ ẩn sau HOME,
        // tuyệt đối không quét đè và không tự động ẩn Overlay.
        if (overlayBlocker.isShowing() || isDismissingOverlay) {
            return
        }

        if (!eventPkg.isNullOrBlank()) {
            lastEventPackage = eventPkg
        }

        // Nguyên tắc 3: Debounce tối thiểu 180ms để gom các sự kiện bắn dày trên ColorOS.
        scheduleDebouncedScan(EVENT_DEBOUNCE_MS)
    }

    /**
     * Quét toàn bộ danh sách windows để phát hiện mọi cửa sổ TYPE_APPLICATION bị cấm
     * (toàn màn hình, Flexible Window không focus, Mini Window, Smart Sidebar,
     * chia đôi màn hình, Dual Apps và fallback cho PiP/game/video khi root == null).
     *
     * Lưu ý chống chớp tắt:
     * - KHÔNG bao giờ gọi overlayBlocker.hide() bên trong hàm này.
     * - Chỉ gọi overlayBlocker.show() khi chưa hiển thị.
     */
    private fun scanAndEnforce(eventPackage: String?) {
        if (!prefs.isBlockingActiveNow() || overlayBlocker.isShowing() || isDismissingOverlay) {
            return
        }

        val blockedPackages = prefs.getBlockedPackages()
        if (blockedPackages.isEmpty()) {
            return
        }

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
                    // Thường gặp ở PiP, game, video SurfaceView/DRM — xử lý an toàn, không crash.
                    sawNullRootAppWindow = true
                } else {
                    val pkg = rootNode.packageName?.toString()
                    if (!pkg.isNullOrBlank() && pkg != packageName && blockedPackages.contains(pkg)) {
                        matchedPackage = pkg
                        break
                    }
                }
            } catch (t: Throwable) {
                sawNullRootAppWindow = true
                Log.w(TAG, "Bỏ qua lỗi đọc root của window id=${window.id}: ${t.message}")
            } finally {
                recycleNodeSafely(rootNode)
            }
        }

        // Fallback: khi window.root == null hoặc windows tạm rỗng, kiểm tra event.packageName.
        if (matchedPackage == null && (sawNullRootAppWindow || appWindowCount == 0)) {
            if (!eventPackage.isNullOrBlank() &&
                eventPackage != packageName &&
                blockedPackages.contains(eventPackage)
            ) {
                matchedPackage = eventPackage
            }
        }

        if (matchedPackage != null) {
            val label = resolveAppLabel(matchedPackage)
            val shown = overlayBlocker.show(matchedPackage, label)
            if (shown) {
                prefs.recordBlockEvent(matchedPackage, label)
            }
        }
        // Không thấy app bị cấm ở 1 lần quét -> giữ nguyên trạng thái (KHÔNG tự ẩn Overlay).
    }

    /**
     * Nguyên tắc 1: Điểm DUY NHẤT ẩn Overlay khi đang bật chế độ chặn.
     * 1. Gọi performGlobalAction(GLOBAL_ACTION_HOME) trước để đẩy app bị cấm xuống nền.
     * 2. Chờ 400ms (trong khoảng 300–500ms) cho hiệu ứng về màn hình chính ổn định.
     * 3. Sau đó mới ẩn Overlay.
     */
    private fun handleOverlayGoHome() {
        if (isDismissingOverlay) return
        isDismissingOverlay = true

        cancelPendingScan()
        cancelPendingHide()
        lastEventPackage = null

        performGlobalAction(GLOBAL_ACTION_HOME)
        mainHandler.postDelayed(hideOverlayAfterHomeRunnable, HIDE_AFTER_HOME_DELAY_MS)
    }

    /**
     * Coalescing debounce: nếu đã có lịch quét trong 180ms tới thì giữ nguyên
     * để tránh tình trạng sự kiện bắn liên tục làm reset timer và bỏ lọt app bị cấm.
     */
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
    }

    private fun schedulePauseExpirationIfNeeded() {
        mainHandler.removeCallbacks(resumeAfterPauseRunnable)
        val remainingMs = prefs.getPausedUntilMs() - System.currentTimeMillis()
        if (remainingMs > 0L) {
            mainHandler.postDelayed(resumeAfterPauseRunnable, remainingMs + 150L)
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
        private const val NOTIFICATION_TIMEOUT_MS = 100L
        private const val EVENT_DEBOUNCE_MS = 180L
        private const val HIDE_AFTER_HOME_DELAY_MS = 400L

        @Volatile
        var isServiceConnected: Boolean = false
            private set
    }
}
