package com.coloros.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GroupCopyHelperTest {

    private fun sampleGroup(id: String, name: String): AppGroup {
        val days = setOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.FRIDAY)
        val win = ScheduleWindow(
            id = "win_orig_1",
            startHour = 8,
            startMinute = 30,
            endHour = 17,
            endMinute = 0,
            activeDays = days,
            strictDuringWindow = true,
            action = WindowAction.STRICT,
            enabled = true,
            label = "Giờ làm"
        )
        return AppGroup(
            id = id,
            name = name,
            colorKey = "violet",
            enabled = true,
            packages = setOf("com.facebook.katana", "com.zhiliaoapp.musically"),
            rules = ScreenZenRules(
                mode = BlockMode.MINDFUL,
                basePauseSeconds = 12,
                extraPausePerOpenSeconds = 4,
                maxSessionMinutes = 20,
                maxDailyOpensPerApp = 6,
                maxDailyMinutesPerApp = 45,
                cooldownMinutes = 10
            ),
            schedule = ScheduleConfig(
                enabled = true,
                strictDuringSchedule = true,
                startHour = 8,
                startMinute = 30,
                endHour = 17,
                endMinute = 0,
                activeDays = days,
                windows = listOf(win),
                outsideAction = WindowAction.ALLOW
            ),
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.HARD, lockDuringStrict = true),
            pausedUntilMs = 999_999L,
            detoxUntilMs = 888_888L
        )
    }

    @Test
    fun buildCopyNameIncrementsCleanlyAndStripsExistingSuffix() {
        assertEquals(
            "Mạng xã hội (bản sao)",
            GroupCopyHelper.buildCopyName("Mạng xã hội", listOf("Mạng xã hội"))
        )
        assertEquals(
            "Mạng xã hội (bản sao 2)",
            GroupCopyHelper.buildCopyName(
                "Mạng xã hội (bản sao)",
                listOf("Mạng xã hội", "Mạng xã hội (bản sao)")
            )
        )
        assertEquals(
            "Mạng xã hội (bản sao 3)",
            GroupCopyHelper.buildCopyName(
                "Mạng xã hội (bản sao 2)",
                listOf("Mạng xã hội", "Mạng xã hội (bản sao)", "Mạng xã hội (bản sao 2)")
            )
        )
    }

    @Test
    fun duplicateGroupCopiesConfigButClearsAppsAndTimers() {
        val source = sampleGroup("g1", "Tập trung")
        val copy = GroupCopyHelper.duplicateGroup(source, listOf(source), nowMs = 123456L)

        assertNotEquals(source.id, copy.id)
        assertEquals("Tập trung (bản sao)", copy.name)
        assertEquals(source.colorKey, copy.colorKey)
        assertEquals(source.enabled, copy.enabled)
        assertTrue(copy.packages.isEmpty())
        assertEquals(0L, copy.pausedUntilMs)
        assertEquals(0L, copy.detoxUntilMs)
        assertEquals(source.rules, copy.rules)
        assertEquals(source.friction, copy.friction)
        assertEquals(source.schedule.windows.size, copy.schedule.windows.size)
        assertNotEquals(source.schedule.windows.first().id, copy.schedule.windows.first().id)
        assertEquals(source.schedule.windows.first().activeDays, copy.schedule.windows.first().activeDays)
        assertEquals(source.schedule.windows.first().label, copy.schedule.windows.first().label)
    }

    @Test
    fun insertAfterSourcePlacesCopyRightNextToOriginal() {
        val g1 = sampleGroup("g1", "Một")
        val g2 = sampleGroup("g2", "Hai")
        val copy = GroupCopyHelper.duplicateGroup(g1, listOf(g1, g2), nowMs = 555L)

        val result = GroupCopyHelper.insertAfterSource(listOf(g1, g2), "g1", copy)
        assertEquals(listOf("g1", copy.id, "g2"), result.map { it.id })
    }
}
