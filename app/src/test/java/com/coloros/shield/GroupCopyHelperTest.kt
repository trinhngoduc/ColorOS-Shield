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
    fun duplicateGroupCopiesEverythingIncludingAppsAndClearsTimers() {
        val source = sampleGroup("g1", "Tập trung")
        val copy = GroupCopyHelper.duplicateGroup(source, listOf(source), nowMs = 123456L)

        assertNotEquals(source.id, copy.id)
        assertEquals("Tập trung (bản sao)", copy.name)
        assertEquals(source.colorKey, copy.colorKey)
        assertEquals(source.enabled, copy.enabled)
        assertEquals(source.packages, copy.packages)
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
    fun findEffectiveActiveGroupPicksStrictestMatchingGroup() {
        val mindful = sampleGroup("g1", "Nhắc nhở").copy(
            packages = setOf("com.facebook.katana"),
            rules = ScreenZenRules(BlockMode.MINDFUL, 5, 2, 15, 5, 30),
            schedule = sampleGroup("g1", "Nhắc nhở").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L
        )
        val strict = sampleGroup("g2", "Chặn cứng").copy(
            packages = setOf("com.facebook.katana"),
            rules = ScreenZenRules(BlockMode.STRICT, 0, 0, 1, 0, 0),
            schedule = sampleGroup("g2", "Chặn cứng").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L
        )
        val detox = sampleGroup("g3", "Detox").copy(
            packages = setOf("com.facebook.katana"),
            rules = ScreenZenRules(BlockMode.MINDFUL, 5, 0, 10, 0, 0),
            schedule = sampleGroup("g3", "Detox").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 5_000L
        )

        assertEquals("g2", ScheduleHelper.findEffectiveActiveGroup(listOf(mindful, strict), "com.facebook.katana", nowMs = 1_000L)?.id)
        assertEquals("g3", ScheduleHelper.findEffectiveActiveGroup(listOf(mindful, strict, detox), "com.facebook.katana", nowMs = 1_000L)?.id)
        assertEquals("g2", ScheduleHelper.findEffectiveActiveGroup(listOf(mindful, strict, detox), "com.facebook.katana", nowMs = 6_000L)?.id)
    }

    @Test
    fun insertAfterSourcePlacesCopyRightNextToOriginal() {
        val g1 = sampleGroup("g1", "Một")
        val g2 = sampleGroup("g2", "Hai")
        val copy = GroupCopyHelper.duplicateGroup(g1, listOf(g1, g2), nowMs = 555L)

        val result = GroupCopyHelper.insertAfterSource(listOf(g1, g2), "g1", copy)
        assertEquals(listOf("g1", copy.id, "g2"), result.map { it.id })
    }

    @Test
    fun hasUnsavedChangesDetectsEditsAccurately() {
        val orig = sampleGroup("g1", "Tập trung")
        val sameCopy = orig.copy(
            schedule = orig.schedule.copy(
                windows = orig.schedule.windows.map { it.copy(id = "different_temp_id") }
            )
        )
        assertEquals(false, GroupCopyHelper.hasUnsavedChanges(orig, sameCopy))
        assertTrue(GroupCopyHelper.hasUnsavedChanges(orig, orig.copy(name = "Tập trung 2")))
        assertTrue(GroupCopyHelper.hasUnsavedChanges(orig, orig.copy(packages = setOf("com.facebook.katana"))))
        assertTrue(
            GroupCopyHelper.hasUnsavedChanges(
                orig,
                orig.copy(rules = orig.rules.copy(basePauseSeconds = 20))
            )
        )
        assertTrue(
            GroupCopyHelper.hasUnsavedChanges(
                orig,
                orig.copy(
                    schedule = orig.schedule.copy(
                        windows = orig.schedule.windows + orig.schedule.windows.first().copy(id = "win_2")
                    )
                )
            )
        )
    }
}
