package com.coloros.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CoreLogicTest {

    private fun calAt(dayOfWeek: Int, hour: Int, minute: Int): Calendar {
        return Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, dayOfWeek)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    @Test
    fun scheduleHelper_overnightWindowMatchesBothSidesOfMidnight() {
        val window = ScheduleWindow(
            id = "night",
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            activeDays = setOf(Calendar.MONDAY),
            strictDuringWindow = true
        )
        assertTrue(ScheduleHelper.isWithinWindow(window, calAt(Calendar.MONDAY, 23, 30)))
        assertTrue(ScheduleHelper.isWithinWindow(window, calAt(Calendar.TUESDAY, 6, 45)))
        assertFalse(ScheduleHelper.isWithinWindow(window, calAt(Calendar.TUESDAY, 7, 0)))
        assertFalse(ScheduleHelper.isWithinWindow(window, calAt(Calendar.MONDAY, 12, 0)))
    }

    @Test
    fun protectionEvaluator_detectsTightenVsWeakenAccurately() {
        val base = AppGroup(
            id = "social",
            name = "Mạng xã hội",
            colorKey = "coral",
            enabled = true,
            packages = setOf("com.facebook.katana"),
            rules = ScreenZenRules(
                mode = BlockMode.MINDFUL,
                basePauseSeconds = 5,
                extraPausePerOpenSeconds = 3,
                maxSessionMinutes = 15,
                maxDailyOpensPerApp = 5,
                maxDailyMinutesPerApp = 30
            ),
            schedule = ScheduleConfig(false, false, 8, 0, 22, 0, setOf(Calendar.MONDAY)),
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.MEDIUM, lockDuringStrict = true)
        )

        val tightened = base.copy(
            packages = base.packages + "com.instagram.android",
            rules = base.rules.copy(basePauseSeconds = 10, maxSessionMinutes = 10)
        )
        assertFalse(ProtectionChangeEvaluator.evaluateGroupEdit(base, tightened).requiresFriction)

        val weakened = base.copy(
            packages = emptySet(),
            rules = base.rules.copy(maxDailyMinutesPerApp = 0)
        )
        val eval = ProtectionChangeEvaluator.evaluateGroupEdit(base, weakened)
        assertTrue(eval.requiresFriction)
        assertTrue(eval.weakeningReasons.size >= 2)
    }

    @Test
    fun frictionLogic_scopedStrictLockOnlyBlocksTargetGroup() {
        val nowMs = System.currentTimeMillis()
        val strictGroup = AppGroup(
            id = "games_night",
            name = "Game đêm",
            colorKey = "blue",
            enabled = true,
            packages = setOf("com.example.game"),
            rules = ScreenZenRules(BlockMode.STRICT, 0, 0, 10, 2, 30),
            schedule = ScheduleConfig(false, true, 0, 0, 0, 0, emptySet()),
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.EXTREME, lockDuringStrict = true)
        )
        val mindfulGroup = strictGroup.copy(
            id = "video",
            name = "Video",
            rules = ScreenZenRules(BlockMode.MINDFUL, 5, 2, 15, 5, 30),
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.GENTLE, lockDuringStrict = false)
        )
        val groups = listOf(strictGroup, mindfulGroup)

        assertNotNull(FrictionLogic.findActiveStrictGroup(groups, nowMs = nowMs))
        assertNotNull(FrictionLogic.findActiveStrictGroup(groups, nowMs = nowMs, scopedGroupId = "games_night"))
        assertNull(FrictionLogic.findActiveStrictGroup(groups, nowMs = nowMs, scopedGroupId = "video"))
    }

    @Test
    fun groupTimerHelper_formatsAndCapsDurations() {
        val ms = GroupTimerHelper.computeDurationMs(days = 2, hours = 3, minutes = 0)
        assertEquals("2n 3g", GroupTimerHelper.formatRemainingDuration(ms))
        val capped = GroupTimerHelper.computeDurationMs(days = 150, hours = 0, minutes = 0)
        assertEquals("90n", GroupTimerHelper.formatRemainingDuration(capped))
        assertEquals("15p", GroupTimerHelper.formatRemainingDuration(15 * 60_000L))
    }

    @Test
    fun frictionLogic_createChallengeUsesCustomPhrases() {
        val cfg = GroupFrictionConfig.defaultFor(FrictionLevel.HARD)
        val custom = listOf("toi tap trung hoc tap moi ngay")
        val challenge = FrictionLogic.createChallenge(cfg, seed = 42L, customPhrases = custom)
        assertEquals("toi tap trung hoc tap moi ngay", challenge.phrasePrompt)
    }

    @Test
    fun screenZenLogic_clampsSessionMinutesAndComputesPause() {
        assertEquals(15, ScreenZenLogic.clampSessionMinutes("30", maxAllowed = 15))
        assertNull(ScreenZenLogic.clampSessionMinutes("0", maxAllowed = 15))
        assertEquals(14, ScreenZenLogic.computePauseSeconds(basePauseSeconds = 5, extraPerOpenSeconds = 3, opensToday = 3))
        assertEquals(60, ScreenZenLogic.computePauseSeconds(basePauseSeconds = 30, extraPerOpenSeconds = 10, opensToday = 10))
    }
}
