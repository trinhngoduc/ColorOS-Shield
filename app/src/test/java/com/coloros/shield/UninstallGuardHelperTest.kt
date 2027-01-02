package com.coloros.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UninstallGuardHelperTest {

    private val ownPkg = "com.coloros.shield"
    private val appName = "ColorOS Shield"
    private val baseNow = 1_700_000_000_000L

    @Test
    fun slidingWindow_requiresSevenAttemptsWithinFifteenMinutesToUnlock() {
        var timestamps = emptyList<Long>()
        var lastEvent = 0L
        var unlockedUntil = 0L

        for (step in 1..6) {
            val now = baseNow + (step * 10_000L)
            val eval = UninstallGuardHelper.evaluateAttempt(timestamps, lastEvent, unlockedUntil, now)
            assertTrue("Attempt $step should count", eval.counted)
            assertFalse("Attempt $step should not unlock yet", eval.unlockedNow)
            assertEquals(step, eval.attemptCount)
            timestamps = eval.attemptTimestamps
            lastEvent = eval.lastEventMs
            unlockedUntil = eval.unlockedUntilMs
        }

        val seventhNow = baseNow + 70_000L
        val eval7 = UninstallGuardHelper.evaluateAttempt(timestamps, lastEvent, unlockedUntil, seventhNow)
        assertTrue(eval7.counted)
        assertTrue(eval7.unlockedNow)
        assertFalse(eval7.alreadyUnlocked)
        assertEquals(seventhNow + UninstallGuardHelper.UNLOCK_GRACE_MS, eval7.unlockedUntilMs)
        assertTrue(eval7.attemptTimestamps.isEmpty())

        // Inside 5-minute grace window: remains unlocked without double-counting.
        val insideGrace = UninstallGuardHelper.evaluateAttempt(
            eval7.attemptTimestamps,
            eval7.lastEventMs,
            eval7.unlockedUntilMs,
            seventhNow + 60_000L
        )
        assertTrue(insideGrace.unlockedNow)
        assertTrue(insideGrace.alreadyUnlocked)
        assertFalse(insideGrace.counted)
    }

    @Test
    fun slidingWindow_expiresOldAttemptsBeyondFifteenMinutes() {
        val sixEarly = (0 until 6).map { baseNow + it * 10_000L }
        val afterWindow = baseNow + UninstallGuardHelper.WINDOW_MS + 1_000L
        val eval = UninstallGuardHelper.evaluateAttempt(
            timestamps = sixEarly,
            lastEventMs = sixEarly.last(),
            unlockedUntilMs = 0L,
            nowMs = afterWindow
        )
        assertTrue(eval.counted)
        assertFalse(eval.unlockedNow)
        assertEquals(6, eval.attemptCount) // 1 expired, 5 remain + 1 new = 6
    }

    @Test
    fun cooldown_ignoresRapidDuplicateEventsFromSameDialog() {
        val first = UninstallGuardHelper.evaluateAttempt(emptyList(), 0L, 0L, baseNow)
        assertTrue(first.counted)
        assertEquals(1, first.attemptCount)

        val rapid = UninstallGuardHelper.evaluateAttempt(
            first.attemptTimestamps,
            first.lastEventMs,
            first.unlockedUntilMs,
            baseNow + 1_000L
        )
        assertFalse(rapid.counted)
        assertEquals(1, rapid.attemptCount)
    }

    @Test
    fun promptDetection_catchesSelfUninstallAndIgnoresSafeScreens() {
        // PackageInstaller dialog for ColorOS Shield -> BLOCK
        assertTrue(
            UninstallGuardHelper.isUninstallPromptForSelf(
                packageName = "com.oplus.packageinstaller",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Bạn có muốn gỡ cài đặt ứng dụng này?", "Hủy", "Gỡ cài đặt")
            )
        )

        // PackageInstaller dialog for ANOTHER app -> ALLOW
        assertFalse(
            UninstallGuardHelper.isUninstallPromptForSelf(
                packageName = "com.oplus.packageinstaller",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("Facebook", "Bạn có muốn gỡ cài đặt ứng dụng này?", "Hủy", "Gỡ cài đặt")
            )
        )

        // App Info screen (no confirm question, has Force Stop / permissions) -> ALLOW
        assertFalse(
            UninstallGuardHelper.isUninstallPromptForSelf(
                packageName = "com.oplus.appdetail",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Buộc dừng", "Gỡ cài đặt", "Quyền", "Lưu trữ")
            )
        )

        // Launcher long-press popup menu -> ALLOW
        assertFalse(
            UninstallGuardHelper.isUninstallPromptForSelf(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Thông tin ứng dụng", "Gỡ cài đặt", "Chia sẻ")
            )
        )

        // Launcher confirmation dialog after tapping uninstall -> BLOCK
        assertTrue(
            UninstallGuardHelper.isUninstallPromptForSelf(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("Gỡ cài đặt ColorOS Shield?", "Bạn có muốn gỡ ứng dụng này khỏi màn hình chính?", "Hủy", "Gỡ cài đặt")
            )
        )

        // Settings confirmation dialog -> BLOCK
        assertTrue(
            UninstallGuardHelper.isUninstallPromptForSelf(
                packageName = "com.android.settings",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Do you want to uninstall this app?", "Cancel", "OK")
            )
        )
    }

    @Test
    fun selfGuard_detectsForceStopAndAccessibilityDisableDialogs() {
        // ColorOS Force Stop confirmation dialog -> FORCE_STOP_CONFIRM
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.FORCE_STOP_CONFIRM,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.appdetail",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "Buộc dừng ColorOS Shield?",
                    "Nếu bạn buộc dừng ứng dụng này, ứng dụng có thể hoạt động không bình thường.",
                    "Hủy",
                    "Buộc dừng"
                )
            )
        )

        // Exact ColorOS floating App Info Force Stop dialog phrasing -> FORCE_STOP_CONFIRM
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.FORCE_STOP_CONFIRM,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.appdetail",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "Thông tin ứng dụng",
                    "ColorOS Shield",
                    "Có thể xảy ra lỗi nếu một ứng dụng bị buộc dừng lại.",
                    "Hủy",
                    "Buộc dừng"
                )
            )
        )

        // Force Stop dialog for another app -> null
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.appdetail",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "Buộc dừng Facebook?",
                    "Nếu bạn buộc dừng ứng dụng này, ứng dụng có thể hoạt động không bình thường.",
                    "Hủy",
                    "Buộc dừng"
                )
            )
        )

        // Accessibility disable dialog for ColorOS Shield -> ACCESSIBILITY_DISABLE_CONFIRM
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.ACCESSIBILITY_DISABLE_CONFIRM,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.android.settings",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "Dừng ColorOS Shield?",
                    "Nhấn OK để dừng dịch vụ Trợ năng.",
                    "Hủy",
                    "OK"
                )
            )
        )
    }

    @Test
    fun selfGuard_alwaysLocksAppInfoAndAccessibilityWithoutDetoxOrActiveGroups() {
        val appInfoTexts = listOf(
            "Thông tin ứng dụng",
            "ColorOS Shield",
            "Mở",
            "Buộc dừng",
            "Gỡ cài đặt",
            "Quản lý thông báo",
            "Mức sử dụng pin"
        )

        // Default -> ALWAYS block ColorOS Shield App Info (no Detox / no active group required)
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.APP_INFO_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.appdetail",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = appInfoTexts
            )
        )

        // ColorOS companion package (securitypermission) -> also blocked
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.APP_INFO_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.securitypermission",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = appInfoTexts
            )
        )

        // Default -> ALWAYS block ColorOS Shield Accessibility detail page
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.APP_INFO_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.android.settings",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "Trợ năng",
                    "ColorOS Shield",
                    "Sử dụng dịch vụ",
                    "Phím tắt"
                )
            )
        )

        // NEVER block other apps' App Info
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.appdetail",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "Thông tin ứng dụng",
                    "Facebook",
                    "Buộc dừng",
                    "Gỡ cài đặt",
                    "Lưu trữ"
                )
            )
        )

        // NEVER block general Settings (Wi-Fi / Bluetooth / Airplane mode)
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.android.settings",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("Cài đặt", "Wi-Fi", "Bluetooth", "Chế độ máy bay", "ColorOS Shield")
            )
        )
    }

    @Test
    fun selfGuard_locksRecentsImmediatelyWhenSelfCardAppearsAndAllowsHomeAndOtherApps() {
        // Inside Recents with ColorOS Shield card visible (NO ••• menu open) -> LOCK IMMEDIATELY
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.RECENTS_MENU_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Đóng")
            )
        )

        // Inside Recents detected via viewId/class hint even without button label -> LOCK IMMEDIATELY
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.RECENTS_MENU_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.coloros.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield"),
                hasRecentsViewIdHint = true
            )
        )

        // Recents `•••` menu for ColorOS Shield -> also blocked
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.RECENTS_MENU_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf(
                    "ColorOS Shield",
                    "Cửa sổ nổi",
                    "Chế độ chia",
                    "Mở khóa",
                    "Ẩn nội dung",
                    "Thông tin ứng dụng",
                    "Quản lý",
                    "Đóng"
                )
            )
        )

        // Recents "Quản lý" background app-lock screen showing ColorOS Shield -> also blocked
        assertEquals(
            UninstallGuardHelper.SelfGuardAction.RECENTS_MENU_LOCK,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("Quản lý", "ColorOS Shield", "Đã khóa", "Đang chạy")
            )
        )

        // Normal Home screen containing ColorOS Shield icon -> ALLOWED
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Tìm kiếm", "Zalo", "Chrome")
            )
        )

        // Home screen even if a shortcut happens to be named "Đóng" alongside Search bar -> ALLOWED
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Đóng", "Tìm kiếm")
            )
        )

        // Recents without ColorOS Shield (other apps only) -> ALLOWED
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("HCM-UTE", "Chrome", "Đóng"),
                hasRecentsViewIdHint = true
            )
        )

        // Home screen long-press menu -> ALLOWED
        assertEquals(
            null,
            UninstallGuardHelper.detectSelfGuardAction(
                packageName = "com.oplus.launcher",
                ownPackageName = ownPkg,
                appName = appName,
                windowTexts = listOf("ColorOS Shield", "Thông tin ứng dụng", "Gỡ cài đặt", "Chia sẻ", "Sửa màn hình")
            )
        )
    }

    @Test
    fun formatRemainingVietnamese_formatsMinutesAndSeconds() {
        assertEquals("14 phút 30 giây", UninstallGuardHelper.formatRemainingVietnamese((14 * 60 + 30) * 1000L))
        assertEquals("5 phút", UninstallGuardHelper.formatRemainingVietnamese(5 * 60 * 1000L))
        assertEquals("45 giây", UninstallGuardHelper.formatRemainingVietnamese(45_000L))
    }
}
