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

    @Test
    fun fullScreenWindowCovered_skipsInactiveGoogleWhenCameraHasNullRootOrHigherLayer() {
        val cameraNullRootActive = WindowVisibilityGuard.VisibleFullScreenWindow(
            windowId = 20,
            layer = 5,
            packageName = null,
            isActiveOrFocused = true
        )
        val googleBg = WindowVisibilityGuard.VisibleFullScreenWindow(
            windowId = 10,
            layer = 2,
            packageName = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
            isActiveOrFocused = false
        )
        assertTrue(
            WindowVisibilityGuard.isFullScreenWindowCovered(
                candidateWindowId = googleBg.windowId,
                candidateLayer = googleBg.layer,
                candidatePackage = googleBg.packageName,
                candidateIsFloating = false,
                candidateIsActiveOrFocused = googleBg.isActiveOrFocused,
                allVisibleFullScreenWindows = listOf(googleBg, cameraNullRootActive)
            )
        )

        // Kể cả Camera tạm thời không có cờ active/focus nhưng nằm layer CAO hơn Google ngầm -> vẫn bỏ qua Google
        val cameraHigherLayer = cameraNullRootActive.copy(isActiveOrFocused = false, layer = 8)
        assertTrue(
            WindowVisibilityGuard.isFullScreenWindowCovered(
                candidateWindowId = googleBg.windowId,
                candidateLayer = googleBg.layer,
                candidatePackage = googleBg.packageName,
                candidateIsFloating = false,
                candidateIsActiveOrFocused = false,
                allVisibleFullScreenWindows = listOf(googleBg, cameraHigherLayer)
            )
        )

        // Google thực sự đang active/focus -> VẪN CHẶN
        val googleActive = googleBg.copy(isActiveOrFocused = true, layer = 9)
        assertFalse(
            WindowVisibilityGuard.isFullScreenWindowCovered(
                candidateWindowId = googleActive.windowId,
                candidateLayer = googleActive.layer,
                candidatePackage = googleActive.packageName,
                candidateIsFloating = false,
                candidateIsActiveOrFocused = true,
                allVisibleFullScreenWindows = listOf(cameraHigherLayer, googleActive)
            )
        )

        // Google mở dạng cửa sổ nổi (floating) trên Camera -> VẪN CHẶN
        assertFalse(
            WindowVisibilityGuard.isFullScreenWindowCovered(
                candidateWindowId = googleBg.windowId,
                candidateLayer = googleBg.layer,
                candidatePackage = googleBg.packageName,
                candidateIsFloating = true,
                candidateIsActiveOrFocused = false,
                allVisibleFullScreenWindows = listOf(cameraNullRootActive)
            )
        )
    }

    @Test
    fun inactiveGoogleWindow_skipsFullScreenStaleWhileKeepingActiveSplitScreenAndFloating() {
        // Google toàn màn hình nhưng không active/focus và event đã cũ -> bỏ qua (tránh báo nhầm trong Camera)
        assertTrue(
            WindowVisibilityGuard.shouldSkipInactiveGoogleWindow(
                observedPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                isFloating = false,
                isActiveOrFocused = false,
                isFullScreenBounds = true,
                lastWindowStatePackage = "com.oplus.camera",
                lastWindowStateAgeMs = 400L,
                hasOtherVisibleFullScreenWindow = false
            )
        )
        assertTrue(
            WindowVisibilityGuard.shouldSkipInactiveGoogleWindow(
                observedPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                isFloating = false,
                isActiveOrFocused = false,
                isFullScreenBounds = true,
                lastWindowStatePackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                lastWindowStateAgeMs = 5_000L,
                hasOtherVisibleFullScreenWindow = false
            )
        )
        // Vừa có sự kiện mở Google trực tiếp và không có app khác che -> vẫn chặn
        assertFalse(
            WindowVisibilityGuard.shouldSkipInactiveGoogleWindow(
                observedPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                isFloating = false,
                isActiveOrFocused = false,
                isFullScreenBounds = true,
                lastWindowStatePackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                lastWindowStateAgeMs = 300L,
                hasOtherVisibleFullScreenWindow = false
            )
        )
        // Chia đôi màn hình (không phải toàn màn hình) -> vẫn chặn dù người dùng chạm nửa còn lại
        assertFalse(
            WindowVisibilityGuard.shouldSkipInactiveGoogleWindow(
                observedPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                isFloating = false,
                isActiveOrFocused = false,
                isFullScreenBounds = false,
                lastWindowStatePackage = "com.oplus.camera",
                lastWindowStateAgeMs = 300L,
                hasOtherVisibleFullScreenWindow = true
            )
        )
        // Google thực sự active/focus -> luôn chặn
        assertFalse(
            WindowVisibilityGuard.shouldSkipInactiveGoogleWindow(
                observedPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                isFloating = false,
                isActiveOrFocused = true,
                isFullScreenBounds = true,
                lastWindowStatePackage = "com.oplus.camera",
                lastWindowStateAgeMs = 300L,
                hasOtherVisibleFullScreenWindow = true
            )
        )
    }

    @Test
    fun fallbackGuard_blocksStaleOrNoiseGoogleEventWhenCameraIsForeground() {
        // Đang có cửa sổ toàn màn hình active (kể cả root == null như Camera) -> tuyệt đối không fallback
        assertFalse(
            WindowVisibilityGuard.shouldAllowFallbackForPackage(
                fallbackPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                eventWasWindowState = true,
                eventAgeMs = 200L,
                hasOtherVisibleFullScreenWindow = false,
                hasActiveOrFocusedFullScreenWindow = true
            )
        )
        // TYPE_WINDOWS_CHANGED noise từ Google -> không fallback
        assertFalse(
            WindowVisibilityGuard.shouldAllowFallbackForPackage(
                fallbackPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                eventWasWindowState = false,
                eventAgeMs = 200L,
                hasOtherVisibleFullScreenWindow = false,
                hasActiveOrFocusedFullScreenWindow = false
            )
        )
        // Event Google quá cũ -> không fallback
        assertFalse(
            WindowVisibilityGuard.shouldAllowFallbackForPackage(
                fallbackPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                eventWasWindowState = true,
                eventAgeMs = 4_000L,
                hasOtherVisibleFullScreenWindow = false,
                hasActiveOrFocusedFullScreenWindow = false
            )
        )
        // Event mở Google tươi, không có app khác che -> cho phép fallback
        assertTrue(
            WindowVisibilityGuard.shouldAllowFallbackForPackage(
                fallbackPackage = SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
                eventWasWindowState = true,
                eventAgeMs = 250L,
                hasOtherVisibleFullScreenWindow = false,
                hasActiveOrFocusedFullScreenWindow = false
            )
        )
    }
}
