package com.coloros.shield

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowVisibilityGuardTest {

    private val w = 1080
    private val h = 2400

    @Test
    fun systemShade_detectsNotificationPanelAndIgnoresStatusBarAndHeadsUp() {
        // Kéo thanh thông báo xuống phủ gần kín màn hình -> tạm bỏ qua quét
        assertTrue(
            WindowVisibilityGuard.isSystemShadeCoveringScreen(
                isSystemWindow = true,
                packageName = "com.android.systemui",
                left = 0, top = 0, right = 1080, bottom = 2400,
                screenWidth = w, screenHeight = h
            )
        )
        // Thanh trạng thái mảnh ở đỉnh -> KHÔNG chặn tạm
        assertFalse(
            WindowVisibilityGuard.isSystemShadeCoveringScreen(
                isSystemWindow = true,
                packageName = "com.android.systemui",
                left = 0, top = 0, right = 1080, bottom = 100,
                screenWidth = w, screenHeight = h
            )
        )
        // Thông báo heads-up nhỏ ở đỉnh -> KHÔNG chặn tạm
        assertFalse(
            WindowVisibilityGuard.isSystemShadeCoveringScreen(
                isSystemWindow = true,
                packageName = "com.android.systemui",
                left = 24, top = 110, right = 1056, bottom = 360,
                screenWidth = w, screenHeight = h
            )
        )
    }

    @Test
    fun windowVisibility_ignoresOffscreenAndCollapsedWindowsWhileKeepingFloatingAndFullScreen() {
        // Cửa sổ Google Discover -1 nằm ngoài mép trái màn hình Launcher
        assertFalse(
            WindowVisibilityGuard.isWindowMeaningfullyVisible(
                left = -1080, top = 0, right = 0, bottom = 2400,
                screenWidth = w, screenHeight = h
            )
        )
        assertFalse(
            WindowVisibilityGuard.isWindowMeaningfullyVisible(
                left = -1080, top = 0, right = 12, bottom = 2400,
                screenWidth = w, screenHeight = h
            )
        )
        // Cửa sổ 0x0 ẩn
        assertFalse(
            WindowVisibilityGuard.isWindowMeaningfullyVisible(
                left = 0, top = 0, right = 0, bottom = 0,
                screenWidth = w, screenHeight = h
            )
        )
        // Cửa sổ nổi hợp lệ vẫn được nhận diện
        assertTrue(
            WindowVisibilityGuard.isWindowMeaningfullyVisible(
                left = 300, top = 400, right = 950, bottom = 1400,
                screenWidth = w, screenHeight = h
            )
        )
        // Cửa sổ toàn màn hình hợp lệ
        assertTrue(
            WindowVisibilityGuard.isWindowMeaningfullyVisible(
                left = 0, top = 0, right = 1080, bottom = 2400,
                screenWidth = w, screenHeight = h
            )
        )
    }

    @Test
    fun coveredFullScreenWindow_skipsInactiveGoogleBehindLauncherButKeepsFloatingAndActive() {
        val activeLauncher = setOf("com.android.launcher")
        // Google toàn màn hình nhưng không active/focus, phía trước là Launcher -> bỏ qua
        assertTrue(
            WindowVisibilityGuard.shouldSkipCoveredFullScreenWindow(
                isFloating = false,
                isActiveOrFocused = false,
                activeFullScreenPackages = activeLauncher,
                observedPackage = "com.google.android.googlequicksearchbox"
            )
        )
        // Google đang mở nổi (floating) trên Launcher -> VẪN CHẶN
        assertFalse(
            WindowVisibilityGuard.shouldSkipCoveredFullScreenWindow(
                isFloating = true,
                isActiveOrFocused = false,
                activeFullScreenPackages = activeLauncher,
                observedPackage = "com.google.android.googlequicksearchbox"
            )
        )
        // Google thực sự đang active/focus -> VẪN CHẶN
        assertFalse(
            WindowVisibilityGuard.shouldSkipCoveredFullScreenWindow(
                isFloating = false,
                isActiveOrFocused = true,
                activeFullScreenPackages = activeLauncher,
                observedPackage = "com.google.android.googlequicksearchbox"
            )
        )
        // Không có app toàn màn hình nào khác đang active -> VẪN CHẶN (tránh lọt)
        assertFalse(
            WindowVisibilityGuard.shouldSkipCoveredFullScreenWindow(
                isFloating = false,
                isActiveOrFocused = false,
                activeFullScreenPackages = emptySet(),
                observedPackage = "com.google.android.googlequicksearchbox"
            )
        )
    }
}
