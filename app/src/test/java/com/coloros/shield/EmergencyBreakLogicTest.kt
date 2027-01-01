package com.coloros.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyBreakLogicTest {

    private val baseNow = 1_700_000_000_000L

    @Test
    fun defaultsMatchExpectedExample() {
        val cfg = EmergencyBreakConfig()
        assertTrue(cfg.enabled)
        assertEquals(5, cfg.maxDailyMinutes)
        assertEquals(5, cfg.maxPerBreakMinutes)
        assertEquals(0, cfg.maxBreaksPerDay)
        assertEquals(5, cfg.cooldownMinutes)
        assertFalse(cfg.requireFriction)
        assertTrue(cfg.allowDuringStrict)
        assertFalse(cfg.allowDuringDetox)
    }

    @Test
    fun dailyAndPerBreakCapsLimitMaxGrantableMinutes() {
        val cfg = EmergencyBreakConfig(
            maxDailyMinutes = 8,
            maxPerBreakMinutes = 5,
            cooldownMinutes = 5
        )
        val first = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = 0L,
            usedCountToday = 0,
            usedMinutesToday = 0,
            storedLastEndedMs = 0L,
            nowMs = baseNow
        )
        assertTrue(first.allowed)
        assertEquals(5, first.maxGrantableMinutes)
        assertEquals(8, first.remainingDailyMinutes)

        val second = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = 0L,
            usedCountToday = 1,
            usedMinutesToday = 5,
            storedLastEndedMs = baseNow - 10 * 60_000L,
            nowMs = baseNow
        )
        assertTrue(second.allowed)
        assertEquals(3, second.maxGrantableMinutes)
        assertEquals(3, second.remainingDailyMinutes)

        val exhausted = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = 0L,
            usedCountToday = 2,
            usedMinutesToday = 8,
            storedLastEndedMs = baseNow - 10 * 60_000L,
            nowMs = baseNow
        )
        assertFalse(exhausted.allowed)
        assertEquals(0, exhausted.remainingDailyMinutes)
    }

    @Test
    fun unlimitedDailyMinutesAllowsFullPerBreakCap() {
        val cfg = EmergencyBreakConfig(maxDailyMinutes = 0, maxPerBreakMinutes = 10, maxBreaksPerDay = 0)
        val status = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = 0L,
            usedCountToday = 4,
            usedMinutesToday = 40,
            storedLastEndedMs = 0L,
            nowMs = baseNow
        )
        assertTrue(status.allowed)
        assertNull(status.remainingDailyMinutes)
        assertNull(status.remainingBreaksToday)
        assertEquals(10, status.maxGrantableMinutes)
    }

    @Test
    fun maxBreaksPerDayBlocksWhenReached() {
        val cfg = EmergencyBreakConfig(maxDailyMinutes = 0, maxPerBreakMinutes = 5, maxBreaksPerDay = 2)
        val blocked = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = 0L,
            usedCountToday = 2,
            usedMinutesToday = 6,
            storedLastEndedMs = baseNow - 60 * 60_000L,
            nowMs = baseNow
        )
        assertFalse(blocked.allowed)
        assertEquals(0, blocked.remainingBreaksToday)
    }

    @Test
    fun cooldownPreventsBackToBackBreaksAndGuardsClockRollback() {
        val cfg = EmergencyBreakConfig(cooldownMinutes = 5)
        val duringCooldown = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = 0L,
            usedCountToday = 1,
            usedMinutesToday = 2,
            storedLastEndedMs = baseNow - 2 * 60_000L,
            nowMs = baseNow
        )
        assertFalse(duringCooldown.allowed)
        assertEquals(3 * 60_000L, duringCooldown.cooldownRemainingMs)

        // Natural expiry recorded via activeUntilMs in the past still triggers cooldown.
        val afterNaturalExpiry = EmergencyBreakLogic.evaluateEligibility(
            config = cfg,
            activeUntilMs = baseNow - 60_000L,
            usedCountToday = 1,
            usedMinutesToday = 3,
            storedLastEndedMs = 0L,
            nowMs = baseNow
        )
        assertFalse(afterNaturalExpiry.allowed)
        assertEquals(4 * 60_000L, afterNaturalExpiry.cooldownRemainingMs)

        // Clock rolled back before last end keeps full cooldown.
        val rollback = EmergencyBreakLogic.computeCooldownRemainingMs(
            lastEndedMs = baseNow + 60_000L,
            cooldownMinutes = 5,
            nowMs = baseNow
        )
        assertEquals(5 * 60_000L, rollback)
    }

    @Test
    fun earlyEndRefundReturnsOnlyUnusedWholeMinutes() {
        assertEquals(
            4,
            EmergencyBreakLogic.computeEarlyEndRefundMinutes(
                startedAtMs = baseNow,
                grantedMinutes = 5,
                nowMs = baseNow + 30_000L
            )
        )
        assertEquals(
            3,
            EmergencyBreakLogic.computeEarlyEndRefundMinutes(
                startedAtMs = baseNow,
                grantedMinutes = 5,
                nowMs = baseNow + 65_000L
            )
        )
        assertEquals(
            0,
            EmergencyBreakLogic.computeEarlyEndRefundMinutes(
                startedAtMs = baseNow,
                grantedMinutes = 5,
                nowMs = baseNow + 5 * 60_000L
            )
        )
    }

    @Test
    fun detoxAndStrictRulesRespectPerGroupToggles() {
        val detoxLockedCfg = EmergencyBreakConfig(allowDuringDetox = false, allowDuringStrict = false)
        val blockedByDetox = EmergencyBreakLogic.evaluateEligibility(
            config = detoxLockedCfg,
            activeUntilMs = 0L,
            usedCountToday = 0,
            usedMinutesToday = 0,
            storedLastEndedMs = 0L,
            nowMs = baseNow,
            groupEnabled = true,
            isGroupDetoxActive = true,
            isGroupStrictScheduleActive = false
        )
        assertFalse(blockedByDetox.allowed)
        assertTrue(blockedByDetox.reason.contains("Detox"))

        val blockedByStrict = EmergencyBreakLogic.evaluateEligibility(
            config = detoxLockedCfg,
            activeUntilMs = 0L,
            usedCountToday = 0,
            usedMinutesToday = 0,
            storedLastEndedMs = 0L,
            nowMs = baseNow,
            groupEnabled = true,
            isGroupDetoxActive = false,
            isGroupStrictScheduleActive = true
        )
        assertFalse(blockedByStrict.allowed)
        assertTrue(blockedByStrict.reason.contains("khóa cứng"))

        val disabledGroup = EmergencyBreakLogic.evaluateEligibility(
            config = EmergencyBreakConfig(),
            activeUntilMs = 0L,
            usedCountToday = 0,
            usedMinutesToday = 0,
            storedLastEndedMs = 0L,
            nowMs = baseNow,
            groupEnabled = false,
            isGroupDetoxActive = false,
            isGroupStrictScheduleActive = false
        )
        assertFalse(disabledGroup.allowed)

        assertFalse(EmergencyBreakLogic.isGroupExemptDuringBreak(detoxLockedCfg, isDetoxActive = true, isStrictScheduleActive = false))
        assertFalse(EmergencyBreakLogic.isGroupExemptDuringBreak(detoxLockedCfg, isDetoxActive = false, isStrictScheduleActive = true))
        assertTrue(EmergencyBreakLogic.isGroupExemptDuringBreak(detoxLockedCfg, isDetoxActive = false, isStrictScheduleActive = false))

        val allowAllCfg = EmergencyBreakConfig(allowDuringDetox = true, allowDuringStrict = true)
        assertTrue(EmergencyBreakLogic.isGroupExemptDuringBreak(allowAllCfg, isDetoxActive = true, isStrictScheduleActive = true))
    }

    @Test
    fun evaluateForGroupResetsUsageOnNewDayAndCapsQuickChipsAtFour() {
        val cfg = EmergencyBreakConfig(maxDailyMinutes = 5, maxPerBreakMinutes = 5, cooldownMinutes = 0)
        val exhaustedYesterday = EmergencyBreakRuntimeState(
            dateKey = "2026-05-01",
            usedCountToday = 3,
            usedMinutesToday = 5,
            lastEndedMs = baseNow - 3 * 3_600_000L
        )
        val todayStatus = EmergencyBreakLogic.evaluateForGroup(
            config = cfg,
            state = exhaustedYesterday,
            todayDateKey = "2026-05-02",
            nowMs = baseNow,
            groupEnabled = true
        )
        assertTrue(todayStatus.allowed)
        assertEquals(0, todayStatus.usedCountToday)
        assertEquals(0, todayStatus.usedMinutesToday)
        assertEquals(5, todayStatus.maxGrantableMinutes)

        assertTrue(EmergencyBreakLogic.suggestQuickDurations(30).size <= 4)
        assertTrue(EmergencyBreakLogic.suggestQuickDurations(120).size <= 4)
        assertEquals(listOf(1, 2, 3, 5), EmergencyBreakLogic.suggestQuickDurations(5))
    }

    @Test
    fun detectWeakeningReasonsIdentifiesRelaxedRulesOnly() {
        val base = EmergencyBreakConfig(
            enabled = true,
            maxDailyMinutes = 5,
            maxPerBreakMinutes = 5,
            maxBreaksPerDay = 2,
            cooldownMinutes = 10,
            requireFriction = true,
            allowDuringStrict = false,
            allowDuringDetox = false
        )

        val tightened = base.copy(
            maxDailyMinutes = 3,
            maxPerBreakMinutes = 3,
            maxBreaksPerDay = 1,
            cooldownMinutes = 15
        )
        assertTrue(EmergencyBreakLogic.detectWeakeningReasons(base, tightened).isEmpty())

        val weakened = base.copy(
            maxDailyMinutes = 0,
            maxPerBreakMinutes = 10,
            maxBreaksPerDay = 5,
            cooldownMinutes = 2,
            requireFriction = false,
            allowDuringStrict = true,
            allowDuringDetox = true
        )
        val reasons = EmergencyBreakLogic.detectWeakeningReasons(base, weakened)
        assertEquals(7, reasons.size)
    }
}
