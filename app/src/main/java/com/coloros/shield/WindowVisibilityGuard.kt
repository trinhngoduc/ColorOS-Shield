package com.coloros.shield

import java.util.Locale

/**
 * Guard kiểm tra cửa sổ thực sự đang hiển thị trước mặt người dùng:
 * - Bỏ qua lúc người dùng đang kéo thanh thông báo / trung tâm điều khiển / màn khóa (`com.android.systemui`).
 * - Bỏ qua các cửa sổ `TYPE_APPLICATION` nằm ngoài màn hình hoặc bị thu gọn 0px (như màn Google Discover -1 của ColorOS).
 * - Bỏ qua cửa sổ toàn màn hình không active/focus khi một cửa sổ toàn màn hình khác (như Launcher) đang ở phía trước.
 */
object WindowVisibilityGuard {

    private val SYSTEM_OVERLAY_PACKAGE_MARKERS = listOf(
        "systemui",
        "keyguard",
        "notification"
    )

    private val CAMERA_PACKAGES = setOf(
        "com.oplus.camera",
        "com.oppo.camera",
        "com.oneplus.camera",
        "com.android.camera",
        "com.android.camera2",
        "com.google.android.GoogleCamera",
        "com.sec.android.app.camera",
        "com.motorola.camera3",
        "com.vivo.camera"
    )

    private val SYSTEM_SHADE_CLASS_MARKERS = listOf(
        "notificationshade",
        "notificationpanel",
        "statusbar",
        "quicksettings",
        "qspanel",
        "keyguard",
        "controlcenter"
    )

    private val NON_SHADE_CLASS_MARKERS = listOf(
        "flexible",
        "zoom",
        "bubble",
        "floating",
        "pip"
    )

    const val FALLBACK_MAX_EVENT_AGE_MS = 2_500L
    const val GOOGLE_FALLBACK_MAX_EVENT_AGE_MS = 1_500L
    const val GOOGLE_INACTIVE_FRESH_EVENT_MS = 1_800L
    const val SHADE_EVENT_GRACE_MS = 1_200L

    data class VisibleFullScreenWindow(
        val windowId: Int,
        val layer: Int,
        val packageName: String?,
        val isActiveOrFocused: Boolean
    )

    data class SystemShadeWindow(
        val layer: Int,
        val isActiveOrFocused: Boolean
    )

    fun isCameraPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return packageName in CAMERA_PACKAGES || packageName.lowercase(Locale.ROOT).endsWith(".camera")
    }

    fun clippedWidth(left: Int, right: Int, screenWidth: Int): Int {
        if (screenWidth <= 0) return (right - left).coerceAtLeast(0)
        val cl = left.coerceIn(0, screenWidth)
        val cr = right.coerceIn(0, screenWidth)
        return (cr - cl).coerceAtLeast(0)
    }

    fun clippedHeight(top: Int, bottom: Int, screenHeight: Int): Int {
        if (screenHeight <= 0) return (bottom - top).coerceAtLeast(0)
        val ct = top.coerceIn(0, screenHeight)
        val cb = bottom.coerceIn(0, screenHeight)
        return (cb - ct).coerceAtLeast(0)
    }

    fun isWindowMeaningfullyVisible(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return true
        val vw = clippedWidth(left, right, screenWidth)
        val vh = clippedHeight(top, bottom, screenHeight)
        return vw >= screenWidth / 7 && vh >= screenHeight / 9
    }

    fun isLikelyFullScreenBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return true
        val vw = clippedWidth(left, right, screenWidth)
        val vh = clippedHeight(top, bottom, screenHeight)
        return vw >= screenWidth * 0.90f && vh >= screenHeight * 0.84f
    }

    fun isSystemShadeCoveringScreen(
        isSystemWindow: Boolean,
        packageName: String?,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        val pkgLower = packageName.orEmpty().lowercase(Locale.ROOT)
        // Bắt buộc phải khớp rõ package thanh thông báo / màn khóa (systemui/keyguard/notification).
        // KHÔNG coi các cửa sổ TYPE_SYSTEM có root == null hoặc của ColorOS (flexiblewindow,
        // smartsidebar, exsystemservice, gesture...) là thanh thông báo, tránh tắt nhầm màn che
        // khi người dùng mở ứng dụng dưới dạng cửa sổ nổi.
        if (pkgLower.isBlank() || !isSystemWindow && SYSTEM_OVERLAY_PACKAGE_MARKERS.none { pkgLower.contains(it) }) {
            return false
        }
        val isShadeCandidate = SYSTEM_OVERLAY_PACKAGE_MARKERS.any { pkgLower.contains(it) }
        if (!isShadeCandidate) return false
        val vw = clippedWidth(left, right, screenWidth)
        val vh = clippedHeight(top, bottom, screenHeight)
        // Bỏ qua thanh trạng thái mảnh (~4% cao), thanh điều hướng (~3%) và heads-up banner (~12%).
        // Hạ ngưỡng chiều cao xuống 30% để bắt cả lúc người dùng đang kéo/lướt dở thanh thông báo.
        return vw >= screenWidth * 0.70f && vh >= screenHeight * 0.30f
    }

    fun isSystemShadeClassName(packageName: String?, className: String?): Boolean {
        val pkgLower = packageName.orEmpty().lowercase(Locale.ROOT)
        if (pkgLower.isBlank() || SYSTEM_OVERLAY_PACKAGE_MARKERS.none { pkgLower.contains(it) }) {
            return false
        }
        val clsLower = className.orEmpty().lowercase(Locale.ROOT)
        if (clsLower.isBlank() || NON_SHADE_CLASS_MARKERS.any { clsLower.contains(it) }) {
            return false
        }
        return SYSTEM_SHADE_CLASS_MARKERS.any { clsLower.contains(it) }
    }

    fun isRecentShadeActivity(lastShadeEventAtMs: Long, nowMs: Long): Boolean {
        return lastShadeEventAtMs > 0L && (nowMs - lastShadeEventAtMs) in 0L..SHADE_EVENT_GRACE_MS
    }

    /**
     * Chỉ tạm bỏ qua việc chặn một cửa sổ nếu thanh thông báo / màn khóa thực sự nằm PHỦ LÊN TRÊN nó
     * (đang active/focus hoặc có layer cao hơn). Nếu một lớp nền systemui nằm DƯỚI cửa sổ nổi,
     * vẫn bắt buộc phải chặn cửa sổ nổi.
     */
    fun isCoveredBySystemShade(
        candidateLayer: Int,
        candidateIsFloating: Boolean,
        candidateIsActiveOrFocused: Boolean,
        shadeWindows: List<SystemShadeWindow>
    ): Boolean {
        if (shadeWindows.isEmpty()) return false
        return shadeWindows.any { shade ->
            if (candidateIsFloating && candidateIsActiveOrFocused) {
                shade.isActiveOrFocused && shade.layer > candidateLayer
            } else {
                shade.isActiveOrFocused || shade.layer > candidateLayer
            }
        }
    }

    fun shouldSkipCoveredFullScreenWindow(
        isFloating: Boolean,
        isActiveOrFocused: Boolean,
        activeFullScreenPackages: Set<String>,
        observedPackage: String?
    ): Boolean {
        if (isFloating || isActiveOrFocused) return false
        if (activeFullScreenPackages.isEmpty()) return false
        return activeFullScreenPackages.any { it != observedPackage }
    }

    /**
     * Kiểm tra cửa sổ toàn màn hình có thực sự đang bị một cửa sổ toàn màn hình khác che khuất không.
     * Xử lý cả trường hợp cửa sổ phía trước (như Camera của ColorOS) trả về `root == null`
     * hoặc nằm ở `layer` cao hơn cửa sổ bị chặn (Google Discover -1 / Google ngầm).
     */
    fun isFullScreenWindowCovered(
        candidateWindowId: Int,
        candidateLayer: Int,
        candidatePackage: String?,
        candidateIsFloating: Boolean,
        candidateIsActiveOrFocused: Boolean,
        allVisibleFullScreenWindows: List<VisibleFullScreenWindow>
    ): Boolean {
        if (candidateIsFloating) return false
        for (other in allVisibleFullScreenWindows) {
            if (other.windowId == candidateWindowId) continue
            val isSamePackage = other.packageName != null && other.packageName == candidatePackage
            if (isSamePackage) continue
            // Có một cửa sổ toàn màn hình khác đang active/focus (kể cả root == null như Camera ColorOS)
            if (!candidateIsActiveOrFocused && other.isActiveOrFocused) {
                return true
            }
            // Cửa sổ toàn màn hình không active/focus nhưng nằm DƯỚI layer của một cửa sổ toàn màn hình khác
            if (!candidateIsActiveOrFocused && other.layer > candidateLayer) {
                return true
            }
        }
        return false
    }

    /**
     * Chống báo nhầm cho `com.google.android.googlequicksearchbox` (Google thường giữ cửa sổ ngầm /
     * Discover -1 / Lens helper toàn màn hình ở trạng thái không active và không focus khi mở Camera).
     * Vẫn giữ nguyên chặn khi:
     * - Google đang mở dạng cửa sổ nổi (floating),
     * - Google đang thực sự active/focus,
     * - Google đang ở chế độ chia đôi màn hình (không phải toàn màn hình), hoặc
     * - Vừa nhận sự kiện TYPE_WINDOW_STATE_CHANGED trực tiếp từ Google và không có cửa sổ app khác che.
     */
    fun shouldSkipInactiveGoogleWindow(
        observedPackage: String?,
        isFloating: Boolean,
        isActiveOrFocused: Boolean,
        isFullScreenBounds: Boolean,
        lastWindowStatePackage: String?,
        lastWindowStateAgeMs: Long,
        hasOtherVisibleFullScreenWindow: Boolean
    ): Boolean {
        if (observedPackage != SharedHostAppFilter.GOOGLE_HOST_PACKAGE) return false
        if (isFloating || isActiveOrFocused) return false
        if (!isFullScreenBounds) return false // Giữ chặn chia đôi màn hình
        if (hasOtherVisibleFullScreenWindow) return true
        val freshDirectGoogleEvent =
            lastWindowStatePackage == SharedHostAppFilter.GOOGLE_HOST_PACKAGE &&
                lastWindowStateAgeMs in 0L..GOOGLE_INACTIVE_FRESH_EVENT_MS
        return !freshDirectGoogleEvent
    }

    /**
     * Chống báo nhầm khi Google giữ cửa sổ phụ/widget/overlay nhỏ hơn toàn màn hình (bị xem là floating)
     * ở trạng thái KHÔNG active/focus lúc người dùng đang lướt thanh thông báo hoặc dùng app khác.
     * Vẫn giữ nguyên chặn khi Google thực sự đang active/focus hoặc vừa có sự kiện mở trực tiếp từ Google.
     */
    fun shouldSkipInactiveGoogleFloatingWindow(
        observedPackage: String?,
        isFloating: Boolean,
        isActiveOrFocused: Boolean,
        lastWindowStatePackage: String?,
        lastWindowStateAgeMs: Long,
        hasOtherVisibleFullScreenWindow: Boolean,
        hasActiveShade: Boolean
    ): Boolean {
        if (observedPackage != SharedHostAppFilter.GOOGLE_HOST_PACKAGE) return false
        if (!isFloating || isActiveOrFocused) return false
        if (hasActiveShade) return true
        val freshDirectGoogleEvent =
            lastWindowStatePackage == SharedHostAppFilter.GOOGLE_HOST_PACKAGE &&
                lastWindowStateAgeMs in 0L..GOOGLE_INACTIVE_FRESH_EVENT_MS
        return hasOtherVisibleFullScreenWindow && !freshDirectGoogleEvent
    }

    /**
     * Chỉ dùng fallback `eventPackage` khi cửa sổ thực sự bị mất root/0 window VÀ sự kiện còn mới.
     * Tuyệt đối không dùng fallback nếu đang có cửa sổ toàn màn hình active/focus (kể cả root == null như Camera)
     * và với Google thì KHÔNG bao giờ dùng `hasNullRootFloatingWindow` để ép fallback (tránh thông báo/popup
     * hệ thống không có root làm nhận nhầm thành đang mở Google).
     */
    fun shouldAllowFallbackForPackage(
        fallbackPackage: String?,
        eventWasWindowState: Boolean,
        eventAgeMs: Long,
        hasOtherVisibleFullScreenWindow: Boolean,
        hasActiveOrFocusedFullScreenWindow: Boolean,
        hasNullRootFloatingWindow: Boolean = false
    ): Boolean {
        if (fallbackPackage.isNullOrBlank()) return false
        if (fallbackPackage == SharedHostAppFilter.GOOGLE_HOST_PACKAGE) {
            if (hasActiveOrFocusedFullScreenWindow || hasOtherVisibleFullScreenWindow) return false
            return eventWasWindowState &&
                eventAgeMs in 0L..GOOGLE_FALLBACK_MAX_EVENT_AGE_MS
        }
        // Khi thấy rõ một cửa sổ nổi đang hiển thị nhưng root == null (rất hay gặp trên ColorOS
        // lúc kéo/mở Flexible Window đè lên Launcher), Launcher toàn màn hình ở bên dưới KHÔNG che nó.
        if (hasActiveOrFocusedFullScreenWindow && !hasNullRootFloatingWindow) return false
        return eventAgeMs in 0L..FALLBACK_MAX_EVENT_AGE_MS
    }
}
