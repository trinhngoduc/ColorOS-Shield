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
        val isShadeCandidate = isSystemWindow || SYSTEM_OVERLAY_PACKAGE_MARKERS.any { pkgLower.contains(it) }
        if (!isShadeCandidate) return false
        val vw = clippedWidth(left, right, screenWidth)
        val vh = clippedHeight(top, bottom, screenHeight)
        // Bỏ qua thanh trạng thái mảnh (~4% cao), thanh điều hướng (~3%) và heads-up banner (~12%).
        return vw >= screenWidth * 0.70f && vh >= screenHeight * 0.45f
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
}
