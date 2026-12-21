package com.coloros.shield

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Dịch vụ Trợ năng chuyên biệt cho ColorOS 16 (Oppo).
 *
 * Nguyên lý:
 * 1. Không chỉ dựa vào event.packageName vì cửa sổ nổi không focus trên ColorOS
 *    thường không phát sự kiện chính xác.
 * 2. Duyệt toàn bộ danh sách [windows] để bắt mọi cửa sổ TYPE_APPLICATION
 *    (Flexible Window, Mini Window, Smart Sidebar, Split Screen, Dual Apps).
 * 3. Khi window.root == null (PiP, game, SurfaceView video), fallback sang
 *    event.packageName và lên lịch quét lại (debounce 300ms) để không lọt lưới.
 * 4. Luôn chặn bằng Overlay toàn màn hình qua WindowManager thay vì chỉ gọi HOME.
 */
class AppBlockerService : AccessibilityService() {

    private lateinit var prefs: PrefsManager
    private lateinit var overlayBlocker: OverlayBlocker
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastEventPackage: String? = null

    private var pendingRescan = false
    private var isRescanFromUserHome = false

    private val rescanRunnable = Runnable {
        pendingRescan = false
        val fromHome = isRescanFromUserHome
        isRescanFromUserHome = false
        scanAndEnforce(
            eventPackage = if (fromHome) null else lastEventPackage,
            allowRetry = false
        )
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PrefsManager.KEY_BLOCKING_ENABLED || key == PrefsManager.KEY_BLOCKED_PACKAGES) {
            mainHandler.post {
                if (!prefs.isBlockingEnabled()) {
                    cancelPendingRescan()
                    overlayBlocker.hide()
                } else {
                    scanAndEnforce(eventPackage = lastEventPackage, allowRetry = true)
                }
            }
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

        // Củng cố cờ trực tiếp trong code phòng trường hợp ROM ghi đè hoặc cache XML cũ.
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED
        info.flags = info.flags or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.notificationTimeout = NOTIFICATION_TIMEOUT_MS
        serviceInfo = info

        isServiceConnected = true
        Log.i(TAG, "AppBlockerService đã kết nối và sẵn sàng quét cửa sổ.")

        // Quét ngay một lần đề phòng người dùng vừa bật quyền khi app bị cấm đang nổi.
        if (prefs.isBlockingEnabled()) {
            scheduleRescan(delayMs = INITIAL_SCAN_DELAY_MS, fromUserHome = false)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!::prefs.isInitialized || !::overlayBlocker.isInitialized) return

        if (!prefs.isBlockingEnabled()) {
            if (overlayBlocker.isShowing()) {
                overlayBlocker.hide()
            }
            return
        }

        val eventPkg = event?.packageName?.toString()
        if (!eventPkg.isNullOrBlank() && eventPkg != packageName) {
            lastEventPackage = eventPkg
        }

        val eventType = event?.eventType
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            scanAndEnforce(eventPackage = eventPkg, allowRetry = true)
        }
    }

    /**
     * Quét toàn bộ cửa sổ hiện hành.
     * Bắt được:
     * - Ứng dụng toàn màn hình
     * - Flexible Window (Cửa sổ nổi) kể cả khi không focus
     * - Mini Window (Cửa sổ thu nhỏ)
     * - Ứng dụng mở từ Smart Sidebar / Thanh cạnh màn hình
     * - Chia đôi màn hình (cả cửa sổ trên và cửa sổ dưới)
     * - Dual Apps / Nhân bản ứng dụng (giữ nguyên packageName)
     * - Picture-in-Picture (qua fallback event.packageName + quét lại 300ms)
     */
    private fun scanAndEnforce(eventPackage: String?, allowRetry: Boolean) {
        if (!prefs.isBlockingEnabled()) {
            cancelPendingRescan()
            overlayBlocker.hide()
            return
        }

        val blockedPackages = prefs.getBlockedPackages()
        if (blockedPackages.isEmpty()) {
            cancelPendingRescan()
            overlayBlocker.hide()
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
                    // Thường gặp ở PiP, game, video SurfaceView/DRM hoặc lúc chuyển cảnh ColorOS.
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
                Log.w(TAG, "Lỗi đọc root của window id=${window.id}: ${t.message}")
            } finally {
                recycleNodeSafely(rootNode)
            }
        }

        // Fallback: khi có cửa sổ ứng dụng nhưng root bị null hoặc danh sách windows rỗng tạm thời,
        // dùng event.packageName để không bỏ lọt PiP / game / video toàn màn hình.
        if (matchedPackage == null && (sawNullRootAppWindow || appWindowCount == 0)) {
            if (!eventPackage.isNullOrBlank() &&
                eventPackage != packageName &&
                blockedPackages.contains(eventPackage)
            ) {
                matchedPackage = eventPackage
            }
        }

        if (matchedPackage != null) {
            cancelPendingRescan()
            val label = resolveAppLabel(matchedPackage)
            overlayBlocker.show(matchedPackage, label)
            return
        }

        // Nếu vẫn còn cửa sổ TYPE_APPLICATION mà root == null, không tắt overlay vội
        // để tránh nhấp nháy/lọt lưới; hẹn quét lại sau 300ms.
        if (sawNullRootAppWindow && allowRetry) {
            scheduleRescan(delayMs = RESCAN_DELAY_MS, fromUserHome = false)
            return
        }

        // Đã xác nhận không còn cửa sổ bị chặn nào đang mở -> tự ẩn lớp phủ.
        cancelPendingRescan()
        overlayBlocker.hide()
    }

    /**
     * Khi người dùng nhấn nút duy nhất trên lớp phủ:
     * 1. Gửi lệnh quay về Màn hình chính (GLOBAL_ACTION_HOME).
     * 2. Tạm ẩn lớp phủ ngay để người dùng thao tác mượt.
     * 3. Lên lịch quét lại sau 450ms: trên ColorOS, cửa sổ nổi (Flexible/Mini Window)
     *    có thể vẫn lơ lửng đè lên màn hình chính -> lớp phủ sẽ bật lại ngay lập tức.
     */
    private fun handleOverlayGoHome() {
        cancelPendingRescan()
        lastEventPackage = null
        performGlobalAction(GLOBAL_ACTION_HOME)
        overlayBlocker.hide()
        scheduleRescan(delayMs = POST_HOME_VERIFY_DELAY_MS, fromUserHome = true)
    }

    private fun scheduleRescan(delayMs: Long, fromUserHome: Boolean) {
        if (pendingRescan) {
            mainHandler.removeCallbacks(rescanRunnable)
        }
        pendingRescan = true
        isRescanFromUserHome = fromUserHome
        mainHandler.postDelayed(rescanRunnable, delayMs)
    }

    private fun cancelPendingRescan() {
        if (pendingRescan) {
            mainHandler.removeCallbacks(rescanRunnable)
            pendingRescan = false
            isRescanFromUserHome = false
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
            // Node đã được recycle trước đó bởi hệ thống.
        }
    }

    override fun onInterrupt() {
        cancelPendingRescan()
        if (::overlayBlocker.isInitialized) {
            overlayBlocker.hide()
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        isServiceConnected = false
        cancelPendingRescan()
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
        private const val NOTIFICATION_TIMEOUT_MS = 80L
        private const val INITIAL_SCAN_DELAY_MS = 200L
        private const val RESCAN_DELAY_MS = 300L
        private const val POST_HOME_VERIFY_DELAY_MS = 450L

        @Volatile
        var isServiceConnected: Boolean = false
            private set
    }
}
