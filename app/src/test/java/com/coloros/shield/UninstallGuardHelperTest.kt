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
    fun formatRemainingVietnamese_formatsMinutesAndSeconds() {
        assertEquals("14 phút 30 giây", UninstallGuardHelper.formatRemainingVietnamese((14 * 60 + 30) * 1000L))
        assertEquals("5 phút", UninstallGuardHelper.formatRemainingVietnamese(5 * 60 * 1000L))
        assertEquals("45 giây", UninstallGuardHelper.formatRemainingVietnamese(45_000L))
    }
}
