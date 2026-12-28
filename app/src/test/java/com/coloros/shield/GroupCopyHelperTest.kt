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
    fun strictEnforcementAndCombinedRulesNeverDropTougherLimits() {
        val gPause = sampleGroup("g1", "Chờ lâu").copy(
            packages = setOf("com.facebook.katana"),
            rules = ScreenZenRules(
                mode = BlockMode.MINDFUL,
                basePauseSeconds = 20,
                extraPausePerOpenSeconds = 5,
                maxSessionMinutes = 30,
                maxDailyOpensPerApp = 0,
                maxDailyMinutesPerApp = 60,
                cooldownMinutes = 0
            ),
            schedule = sampleGroup("g1", "Chờ lâu").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L
        )
        val gCooldown = sampleGroup("g2", "Nghỉ dài").copy(
            packages = setOf("com.facebook.katana"),
            rules = ScreenZenRules(
                mode = BlockMode.MINDFUL,
                basePauseSeconds = 5,
                extraPausePerOpenSeconds = 2,
                maxSessionMinutes = 10,
                maxDailyOpensPerApp = 3,
                maxDailyMinutesPerApp = 25,
                cooldownMinutes = 15
            ),
            schedule = sampleGroup("g2", "Nghỉ dài").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L
        )
        val active = ScheduleHelper.findAllActiveGroupsForPackage(listOf(gPause, gCooldown), "com.facebook.katana", nowMs = 1_000L)
        val combined = ScheduleHelper.combineActiveRules(active, nowMs = 1_000L)!!
        assertEquals(20, combined.basePauseSeconds)
        assertEquals(5, combined.extraPausePerOpenSeconds)
        assertEquals(10, combined.maxSessionMinutes)
        assertEquals(3, combined.maxDailyOpensPerApp)
        assertEquals(25, combined.maxDailyMinutesPerApp)
        assertEquals(15, combined.cooldownMinutes)

        val strictGroup = gCooldown.copy(rules = gCooldown.rules.copy(mode = BlockMode.STRICT))
        assertTrue(ScheduleHelper.isGroupStrictEnforcedNow(strictGroup, nowMs = 1_000L))
        assertEquals(false, ScheduleHelper.isGroupStrictEnforcedNow(gPause, nowMs = 1_000L))
        assertEquals(false, ScheduleHelper.isGroupStrictEnforcedNow(strictGroup.copy(pausedUntilMs = 9_999L), nowMs = 1_000L))
        assertTrue(ScheduleHelper.isGroupStrictEnforcedNow(gPause.copy(detoxUntilMs = 9_999L), nowMs = 1_000L))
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
        assertTrue(
            GroupCopyHelper.hasUnsavedChanges(
                orig,
                orig.copy(blockedWebRules = setOf("facebook.com"))
            )
        )
    }

    @Test
    fun groupWebRules_duplicateResolvePriorityAndFrictionEvaluation() {
        val base = sampleGroup("g1", "Nhắc nhở").copy(
            packages = emptySet(),
            blockedWebRules = setOf("facebook.com", "reddit.com"),
            rules = ScreenZenRules(BlockMode.MINDFUL, 5, 0, 10, 0, 0),
            schedule = sampleGroup("g1", "Nhắc nhở").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L
        )
        val copy = GroupCopyHelper.duplicateGroup(base, listOf(base), nowMs = 1_000L)
        assertEquals(base.blockedWebRules, copy.blockedWebRules)

        val strict = base.copy(
            id = "g2",
            name = "Khóa cứng",
            blockedWebRules = setOf("facebook.com"),
            rules = base.rules.copy(mode = BlockMode.STRICT)
        )
        val resolved = ScheduleHelper.findEffectiveActiveGroupForWebRule(
            groups = listOf(base, strict),
            host = "m.facebook.com",
            path = "/story.php",
            nowMs = 1_000L
        )
        assertEquals("g2", resolved?.first?.id)
        assertEquals("facebook.com", resolved?.second)

        val pausedStrict = strict.copy(pausedUntilMs = 5_000L)
        val fallbackMindful = ScheduleHelper.findEffectiveActiveGroupForWebRule(
            groups = listOf(base, pausedStrict),
            host = "fb.watch",
            path = "/xyz",
            nowMs = 1_000L
        )
        assertEquals("g1", fallbackMindful?.first?.id)

        // Thêm trang web mới -> không cần ma sát
        val addEval = ProtectionChangeEvaluator.evaluateGroupEdit(
            oldGroup = base,
            newGroup = base.copy(blockedWebRules = base.blockedWebRules + "tiktok.com"),
            appLabels = emptyMap()
        )
        assertEquals(false, addEval.requiresFriction)

        // Gỡ trang web đang chặn -> bắt buộc qua ma sát
        val removeEval = ProtectionChangeEvaluator.evaluateGroupEdit(
            oldGroup = base,
            newGroup = base.copy(blockedWebRules = setOf("reddit.com")),
            appLabels = emptyMap()
        )
        assertTrue(removeEval.requiresFriction)
    }

    @Test
    fun groupContentRules_defaultsOffAndEnforcesPerGroupSchedulePriorityAndFriction() {
        val defaults = GroupContentRules()
        assertEquals(false, defaults.hasAnyEnabled())
        assertEquals(0, defaults.enabledTotalCount())
        assertEquals(ContentBlockAction.BACK, defaults.action)

        val mindful = sampleGroup("g1", "Nhắc nhở").copy(
            packages = emptySet(),
            blockedWebRules = emptySet(),
            contentRules = GroupContentRules(
                blockFacebookReels = true,
                blockWebFacebook = true,
                action = ContentBlockAction.BACK
            ),
            rules = ScreenZenRules(BlockMode.MINDFUL, 5, 0, 10, 0, 0),
            schedule = sampleGroup("g1", "Nhắc nhở").schedule.copy(enabled = false),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L
        )
        val copy = GroupCopyHelper.duplicateGroup(mindful, listOf(mindful), nowMs = 2_000L)
        assertEquals(mindful.contentRules, copy.contentRules)
        assertTrue(
            GroupCopyHelper.hasUnsavedChanges(
                mindful,
                mindful.copy(contentRules = mindful.contentRules.copy(blockZaloVideo = true))
            )
        )
        assertTrue(
            GroupCopyHelper.hasUnsavedChanges(
                mindful,
                mindful.copy(contentRules = mindful.contentRules.copy(action = ContentBlockAction.OVERLAY))
            )
        )

        val strict = mindful.copy(
            id = "g2",
            name = "Chặn cứng",
            rules = mindful.rules.copy(mode = BlockMode.STRICT),
            contentRules = GroupContentRules(
                blockFacebookReels = true,
                blockShopeeVideo = true,
                blockWebFacebook = true,
                action = ContentBlockAction.OVERLAY
            )
        )
        val pausedOnlyYoutube = mindful.copy(
            id = "g3",
            name = "Tạm nghỉ",
            pausedUntilMs = 9_999L,
            contentRules = GroupContentRules(blockYoutubeShorts = true)
        )

        val effectiveConfig = ScheduleHelper.buildEffectiveContentConfig(
            groups = listOf(mindful, strict, pausedOnlyYoutube),
            nowMs = 1_000L
        )
        assertTrue(effectiveConfig.blockFacebookReels)
        assertTrue(effectiveConfig.blockShopeeVideo)
        assertEquals(false, effectiveConfig.blockYoutubeShorts)
        assertEquals(false, effectiveConfig.hasWebEnabled())

        assertEquals(
            "g2",
            ScheduleHelper.findEffectiveActiveGroupForContentRule(
                groups = listOf(mindful, strict, pausedOnlyYoutube),
                ruleKey = "app:facebook_reels",
                nowMs = 1_000L
            )?.id
        )
        assertEquals(
            null,
            ScheduleHelper.findEffectiveActiveGroupForContentRule(
                groups = listOf(mindful, strict, pausedOnlyYoutube),
                ruleKey = "app:youtube_shorts",
                nowMs = 1_000L
            )
        )
        val webHit = ScheduleHelper.findEffectiveActiveGroupForWebRule(
            groups = listOf(mindful, strict),
            host = "m.facebook.com",
            path = "/reel/123",
            nowMs = 1_000L
        )
        assertEquals("g2", webHit?.first?.id)
        assertEquals("facebook.com", webHit?.second)

        val webFbWatch = ScheduleHelper.findEffectiveActiveGroupForWebRule(
            groups = listOf(mindful, strict.copy(pausedUntilMs = 5_000L)),
            host = "fb.watch",
            path = "/abc",
            nowMs = 1_000L
        )
        assertEquals("g1", webFbWatch?.first?.id)

        // Bật thêm luật mới -> không cần ma sát
        assertEquals(
            false,
            ProtectionChangeEvaluator.evaluateGroupEdit(
                oldGroup = mindful,
                newGroup = mindful.copy(contentRules = mindful.contentRules.copy(blockInstagramReels = true))
            ).requiresFriction
        )
        // Tắt luật đang bật -> bắt buộc ma sát
        assertTrue(
            ProtectionChangeEvaluator.evaluateGroupEdit(
                oldGroup = mindful,
                newGroup = mindful.copy(contentRules = mindful.contentRules.copy(blockFacebookReels = false))
            ).requiresFriction
        )
    }
}
