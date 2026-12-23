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
        val duringStrict = calAt(Calendar.MONDAY, 23, 0)
        val outsideStrict = calAt(Calendar.MONDAY, 14, 0)
        val nightSchedule = ScheduleConfig(
            enabled = true,
            strictDuringSchedule = true,
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            activeDays = setOf(Calendar.MONDAY),
            outsideAction = WindowAction.ALLOW,
            windows = listOf(
                ScheduleWindow(
                    id = "night",
                    startHour = 22,
                    startMinute = 0,
                    endHour = 7,
                    endMinute = 0,
                    activeDays = setOf(Calendar.MONDAY),
                    strictDuringWindow = true,
                    action = WindowAction.STRICT
                )
            )
        )
        val strictGroup = AppGroup(
            id = "games_night",
            name = "Game đêm",
            colorKey = "blue",
            enabled = true,
            packages = setOf("com.example.game"),
            rules = ScreenZenRules(BlockMode.STRICT, 0, 0, 10, 2, 30),
            schedule = nightSchedule,
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.EXTREME, lockDuringStrict = true)
        )
        val mindfulGroup = strictGroup.copy(
            id = "video",
            name = "Video",
            rules = ScreenZenRules(BlockMode.MINDFUL, 5, 2, 15, 5, 30),
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.GENTLE, lockDuringStrict = false)
        )
        val groups = listOf(strictGroup, mindfulGroup)

        assertNotNull(FrictionLogic.findActiveStrictGroup(groups, calendar = duringStrict, nowMs = nowMs))
        assertNotNull(FrictionLogic.findActiveStrictGroup(groups, calendar = duringStrict, nowMs = nowMs, scopedGroupId = "games_night"))
        assertNull(FrictionLogic.findActiveStrictGroup(groups, calendar = duringStrict, nowMs = nowMs, scopedGroupId = "video"))
        assertNull(FrictionLogic.findActiveStrictGroup(groups, calendar = outsideStrict, nowMs = nowMs, scopedGroupId = "games_night"))
    }

    @Test
    fun frictionLogic_unscheduledOrAllWeekStrictNeverBricksSettings() {
        val nowMs = System.currentTimeMillis()
        val unscheduledStrict = AppGroup(
            id = "forgot_sched",
            name = "Quên bật lịch",
            colorKey = "coral",
            enabled = true,
            packages = setOf("com.example.app"),
            rules = ScreenZenRules(BlockMode.STRICT, 0, 0, 10, 2, 30),
            schedule = ScheduleConfig(false, true, 0, 0, 0, 0, emptySet()),
            friction = GroupFrictionConfig.defaultFor(FrictionLevel.EXTREME, lockDuringStrict = true)
        )
        // App vẫn bị chặn cứng khi mở...
        assertEquals(WindowAction.STRICT, ScheduleHelper.resolveActionAt(unscheduledStrict, calAt(Calendar.TUESDAY, 15, 0)))
        // ...nhưng KHÔNG khóa chết màn hình cài đặt (vẫn cho sửa qua Khóa ma sát)
        assertNull(FrictionLogic.findActiveStrictGroup(listOf(unscheduledStrict), calAt(Calendar.TUESDAY, 15, 0), nowMs))

        val allWeekStrict = unscheduledStrict.copy(
            id = "all_week_strict",
            schedule = ScheduleConfig(
                enabled = true,
                strictDuringSchedule = true,
                startHour = 0,
                startMinute = 0,
                endHour = 0,
                endMinute = 0,
                activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS,
                outsideAction = WindowAction.STRICT,
                windows = emptyList()
            )
        )
        assertFalse(ScheduleHelper.hasAnyNonStrictMinute(allWeekStrict.schedule, allWeekStrict.rules.mode))
        assertNull(FrictionLogic.findActiveStrictGroup(listOf(allWeekStrict), calAt(Calendar.TUESDAY, 15, 0), nowMs))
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

    @Test
    fun scheduleHelper_breaksOnlyAndOverlapSpecificity() {
        val cfg = ScheduleConfig(
            enabled = true,
            strictDuringSchedule = true,
            startHour = 12,
            startMinute = 0,
            endHour = 13,
            endMinute = 0,
            activeDays = setOf(Calendar.MONDAY),
            outsideAction = WindowAction.STRICT,
            windows = listOf(
                ScheduleWindow(
                    id = "lunch",
                    startHour = 12, startMinute = 0, endHour = 13, endMinute = 0,
                    activeDays = setOf(Calendar.MONDAY),
                    action = WindowAction.ALLOW
                )
            )
        )
        assertEquals(WindowAction.STRICT, ScheduleHelper.resolveActionAt(cfg, BlockMode.MINDFUL, calAt(Calendar.MONDAY, 10, 0)))
        assertEquals(WindowAction.ALLOW, ScheduleHelper.resolveActionAt(cfg, BlockMode.MINDFUL, calAt(Calendar.MONDAY, 12, 30)))

        // Khung ngắn hơn (nghỉ trưa 12h–13h) thắng khung dài hơn (làm việc 8h–17h)
        val nested = cfg.copy(
            outsideAction = WindowAction.ALLOW,
            windows = listOf(
                ScheduleWindow(
                    id = "work", startHour = 8, startMinute = 0, endHour = 17, endMinute = 0,
                    activeDays = setOf(Calendar.MONDAY), action = WindowAction.STRICT
                ),
                ScheduleWindow(
                    id = "lunch", startHour = 12, startMinute = 0, endHour = 13, endMinute = 0,
                    activeDays = setOf(Calendar.MONDAY), action = WindowAction.ALLOW
                )
            )
        )
        assertEquals(WindowAction.STRICT, ScheduleHelper.resolveActionAt(nested, BlockMode.MINDFUL, calAt(Calendar.MONDAY, 9, 0)))
        assertEquals(WindowAction.ALLOW, ScheduleHelper.resolveActionAt(nested, BlockMode.MINDFUL, calAt(Calendar.MONDAY, 12, 15)))
        assertEquals(WindowAction.ALLOW, ScheduleHelper.resolveActionAt(nested, BlockMode.MINDFUL, calAt(Calendar.MONDAY, 18, 0)))
    }

    @Test
    fun screenZenLogic_enforcesCooldownBetweenSessions() {
        val rules = ScreenZenRules(
            mode = BlockMode.MINDFUL,
            basePauseSeconds = 5,
            extraPausePerOpenSeconds = 2,
            maxSessionMinutes = 15,
            maxDailyOpensPerApp = 0,
            maxDailyMinutesPerApp = 0,
            cooldownMinutes = 10
        )
        val blocked = ScreenZenLogic.evaluateUnlockEligibility(
            rules = rules,
            inStrictScheduleWindow = false,
            dailyOpensUsed = 1,
            dailyMinutesUsed = 5,
            cooldownRemainingMs = 4 * 60_000L
        )
        assertFalse(blocked.allowed)
        assertTrue(blocked.reason.contains("nghỉ"))

        val allowed = ScreenZenLogic.evaluateUnlockEligibility(
            rules = rules,
            inStrictScheduleWindow = false,
            dailyOpensUsed = 1,
            dailyMinutesUsed = 5,
            cooldownRemainingMs = 0L
        )
        assertTrue(allowed.allowed)
    }

    @Test
    fun sharedHostAppFilter_exemptsGeminiAndLensWithoutExemptingSearchHome() {
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.GEMINI,
            SharedHostAppFilter.classifyGoogleClassName(
                "com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity"
            )
        )
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.CIRCLE_TO_SEARCH,
            SharedHostAppFilter.classifyGoogleClassName(
                "com.google.android.apps.search.omnient.host.activity.OmnientActivity"
            )
        )
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.LENS,
            SharedHostAppFilter.classifyGoogleClassName(
                "com.google.android.apps.search.lens.LensActivity"
            )
        )
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.SEARCH_MAIN,
            SharedHostAppFilter.classifyGoogleClassName(
                "com.google.android.apps.search.googleapp.activity.GoogleAppActivity"
            )
        )
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.UNKNOWN,
            SharedHostAppFilter.classifyGoogleClassName("android.widget.FrameLayout")
        )

        // View ID nút mic/lens đơn lẻ trên thanh tìm kiếm KHÔNG được miễn trừ nhầm Google Search
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.SEARCH_MAIN,
            SharedHostAppFilter.classifyViewIds(
                listOf("com.google.android.googlequicksearchbox:id/search_plate", "lens_icon")
            )
        )
        assertEquals(
            SharedHostAppFilter.GoogleSubApp.GEMINI,
            SharedHostAppFilter.classifyViewIds(
                listOf("com.google.android.googlequicksearchbox:id/assistant_robin_chat_input")
            )
        )

        // SessionTracker: mở từ icon Gemini -> chuyển vào googlequicksearchbox -> miễn trừ
        val tracker = SharedHostAppFilter.SessionTracker()
        val t0 = 1_000_000L
        tracker.onWindowStateEvent(
            SharedHostAppFilter.COMPANION_GEMINI_PACKAGE,
            "com.google.android.apps.bard.shellapp.BardEntryPointActivity",
            t0,
            isCompanionBlocked = { false }
        )
        tracker.onWindowStateEvent(
            SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
            "com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity",
            t0 + 200L,
            isCompanionBlocked = { false }
        )
        assertTrue(tracker.shouldExemptGoogleHost(null, t0 + 300L, isCompanionBlocked = { false }))
        // Nếu người dùng TỰ THÊM Gemini vào nhóm chặn -> không miễn trừ nữa
        assertFalse(tracker.shouldExemptGoogleHost(null, t0 + 300L, isCompanionBlocked = { it == SharedHostAppFilter.COMPANION_GEMINI_PACKAGE }))
        // Nếu thoát ra Home -> xóa phiên miễn trừ, lần sau mở Google Search sẽ chặn lại
        tracker.clearIfHostNotVisible(hostVisible = false, nowMs = t0 + 10_000L)
        tracker.onWindowStateEvent(
            SharedHostAppFilter.GOOGLE_HOST_PACKAGE,
            "com.google.android.apps.search.googleapp.activity.GoogleAppActivity",
            t0 + 11_000L,
            isCompanionBlocked = { false }
        )
        assertFalse(tracker.shouldExemptGoogleHost(null, t0 + 11_100L, isCompanionBlocked = { false }))
    }

    @Test
    fun monitoringMode_parsesKeysSafely() {
        assertEquals(MonitoringMode.USAGE_STATS, MonitoringMode.fromKey("usage_stats"))
        assertEquals(MonitoringMode.ACCESSIBILITY, MonitoringMode.fromKey("accessibility"))
        assertEquals(MonitoringMode.ACCESSIBILITY, MonitoringMode.fromKey(null))
        assertEquals(MonitoringMode.ACCESSIBILITY, MonitoringMode.fromKey("unknown"))
    }

    @Test
    fun foregroundWindowTracker_keepsFloatingWindowVisibleUntilStopped() {
        val tracker = ForegroundWindowTracker()
        val t0 = 10_000L

        // Mở Chrome toàn màn hình
        tracker.onEvent("com.android.chrome", "Main", ForegroundWindowTracker.EVENT_ACTIVITY_RESUMED, t0)
        // Mở Facebook dưới dạng cửa sổ nổi
        tracker.onEvent("com.facebook.katana", "Home", ForegroundWindowTracker.EVENT_ACTIVITY_RESUMED, t0 + 100L)
        // Chạm lại vào Chrome phía sau -> Facebook PAUSED nhưng CHƯA STOPPED
        tracker.onEvent("com.facebook.katana", "Home", ForegroundWindowTracker.EVENT_ACTIVITY_PAUSED, t0 + 200L, trackMultiWindow = true)
        tracker.onEvent("com.android.chrome", "Main", ForegroundWindowTracker.EVENT_ACTIVITY_RESUMED, t0 + 250L)

        // Facebook vẫn PHẢI nằm trong danh sách visible!
        assertTrue(tracker.getVisiblePackages().contains("com.facebook.katana"))
        assertEquals(listOf("com.android.chrome", "com.facebook.katana"), tracker.getVisiblePackages())

        // Đóng 1 activity phụ khác của Facebook không làm mất activity Home đang mở
        tracker.onEvent("com.facebook.katana", "Other", ForegroundWindowTracker.EVENT_ACTIVITY_STOPPED, t0 + 300L)
        assertTrue(tracker.getVisiblePackages().contains("com.facebook.katana"))

        // Đóng hẳn cửa sổ nổi Facebook -> STOPPED
        tracker.onEvent("com.facebook.katana", "Home", ForegroundWindowTracker.EVENT_ACTIVITY_STOPPED, t0 + 400L)
        assertFalse(tracker.getVisiblePackages().contains("com.facebook.katana"))
        assertEquals(listOf("com.android.chrome"), tracker.getVisiblePackages())
    }

    @Test
    fun monitoringModeHelper_handlesAutoFailoverAndRecovery() {
        // Trợ năng đang bật -> dùng Trợ năng, không failover
        assertEquals(
            MonitoringMode.ACCESSIBILITY,
            MonitoringModeHelper.resolveEffectiveEngine(
                preferredMode = MonitoringMode.ACCESSIBILITY,
                accessibilityConnected = true,
                usageStatsGranted = true,
                autoFallbackEnabled = true,
                blockingEnabled = true
            )
        )
        assertFalse(
            MonitoringModeHelper.isFailoverActive(
                preferredMode = MonitoringMode.ACCESSIBILITY,
                accessibilityConnected = true,
                usageStatsGranted = true,
                autoFallbackEnabled = true,
                blockingEnabled = true
            )
        )

        // Trợ năng bị tắt + có bật dự phòng + có quyền UsageStats -> tự nhảy sang UsageStats!
        assertEquals(
            MonitoringMode.USAGE_STATS,
            MonitoringModeHelper.resolveEffectiveEngine(
                preferredMode = MonitoringMode.ACCESSIBILITY,
                accessibilityConnected = false,
                usageStatsGranted = true,
                autoFallbackEnabled = true,
                blockingEnabled = true
            )
        )
        assertTrue(
            MonitoringModeHelper.isFailoverActive(
                preferredMode = MonitoringMode.ACCESSIBILITY,
                accessibilityConnected = false,
                usageStatsGranted = true,
                autoFallbackEnabled = true,
                blockingEnabled = true
            )
        )

        // Tắt dự phòng -> không tự nhảy
        assertNull(
            MonitoringModeHelper.resolveEffectiveEngine(
                preferredMode = MonitoringMode.ACCESSIBILITY,
                accessibilityConnected = false,
                usageStatsGranted = true,
                autoFallbackEnabled = false,
                blockingEnabled = true
            )
        )

        // Đang tắt bảo vệ tổng -> cả hai đều dừng
        assertNull(
            MonitoringModeHelper.resolveEffectiveEngine(
                preferredMode = MonitoringMode.ACCESSIBILITY,
                accessibilityConnected = false,
                usageStatsGranted = true,
                autoFallbackEnabled = true,
                blockingEnabled = false
            )
        )
    }

    @Test
    fun systemGuardPackages_mapsColorOsCompanionsAndFlagsSensitiveWindows() {
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.android.settings"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.oplus.settings"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.coloros.settings"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.oplus.appdetail"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.oplus.securitypermission"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.oplus.appmanager"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.coloros.safecenter"))
        assertTrue(SystemGuardPackages.isHideOverlaySensitive("com.google.android.permissioncontroller"))
        assertFalse(SystemGuardPackages.isHideOverlaySensitive("com.zhiliaoapp.musically"))

        // Khi người dùng thêm Cài đặt (AOSP) -> mọi gói Cài đặt / App Info của ColorOS tự dùng luật của Cài đặt
        val blockedOnlySettings: (String) -> Boolean = { it == "com.android.settings" }
        assertEquals(
            "com.android.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.android.settings", blockedOnlySettings)
        )
        assertEquals(
            "com.android.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.oplus.settings", blockedOnlySettings)
        )
        assertEquals(
            "com.android.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.coloros.settings", blockedOnlySettings)
        )
        assertEquals(
            "com.android.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.oplus.appdetail", blockedOnlySettings)
        )
        assertEquals(
            "com.android.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.oplus.securitypermission", blockedOnlySettings)
        )
        assertEquals(
            "com.android.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.coloros.safecenter", blockedOnlySettings)
        )

        // Khi người dùng thêm com.oplus.settings -> com.android.settings và gói phụ cũng tự khớp
        val blockedOplusSettings: (String) -> Boolean = { it == "com.oplus.settings" }
        assertEquals(
            "com.oplus.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.android.settings", blockedOplusSettings)
        )
        assertEquals(
            "com.oplus.settings",
            SystemGuardPackages.resolveEffectiveRulePackage("com.oplus.appmanager", blockedOplusSettings)
        )

        // Không chặn nhầm khi người dùng KHÔNG thêm Cài đặt
        assertNull(
            SystemGuardPackages.resolveEffectiveRulePackage("com.oplus.appdetail") { false }
        )

        // Ứng dụng thường vẫn trả đúng package của nó nếu bị chặn
        assertEquals(
            "com.facebook.katana",
            SystemGuardPackages.resolveEffectiveRulePackage("com.facebook.katana") { it == "com.facebook.katana" }
        )
    }

    @Test
    fun scheduleStatusCalculator_handlesOvernightNestedDetoxCooldownAndQuota() {
        val allDays = ScheduleHelper.DAY_ORDER.toSet()
        val mindfulRules = ScreenZenRules(
            mode = BlockMode.MINDFUL,
            basePauseSeconds = 5,
            extraPausePerOpenSeconds = 0,
            maxSessionMinutes = 10,
            maxDailyOpensPerApp = 3,
            maxDailyMinutesPerApp = 30,
            cooldownMinutes = 15
        )

        // 1) Khung khóa cứng qua đêm 21:00–05:00, đang ở 22:30 -> Mở tự do lúc 05:00 ngày mai
        val overnightSchedule = ScheduleConfig(
            enabled = true,
            strictDuringSchedule = true,
            startHour = 21,
            startMinute = 0,
            endHour = 5,
            endMinute = 0,
            activeDays = allDays,
            windows = listOf(
                ScheduleWindow("w1", 21, 0, 5, 0, allDays, true, WindowAction.STRICT, true)
            ),
            outsideAction = WindowAction.ALLOW
        )
        val cal2230 = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 22, 22, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val infoNight = ScheduleStatusCalculator.compute(
            group = null,
            rules = mindfulRules,
            schedule = overnightSchedule,
            opensToday = 0,
            minutesUsedToday = 0,
            cooldownRemainingMs = 0L,
            detoxRemainingMs = 0L,
            nowMs = cal2230.timeInMillis
        )
        assertEquals("21:00–05:00", infoNight.currentWindowRange)
        assertTrue(infoNight.hasAutoUnlock)
        assertEquals("Mở tự do lúc", infoNight.nextUnlockLabel)
        val expected0500 = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 5, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expected0500, infoNight.nextUnlockAtMs)

        // 2) Giờ làm 08:00–17:00 khóa cứng có khung nghỉ trưa 12:00–13:00 -> đang ở 10:00 -> Mở tự do lúc 12:00
        val nestedSchedule = ScheduleConfig(
            enabled = true,
            strictDuringSchedule = true,
            startHour = 8,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            activeDays = allDays,
            windows = listOf(
                ScheduleWindow("work", 8, 0, 17, 0, allDays, true, WindowAction.STRICT, true),
                ScheduleWindow("lunch", 12, 0, 13, 0, allDays, false, WindowAction.ALLOW, true)
            ),
            outsideAction = WindowAction.ALLOW
        )
        val cal1000 = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 22, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val infoNested = ScheduleStatusCalculator.compute(
            group = null,
            rules = mindfulRules,
            schedule = nestedSchedule,
            opensToday = 0,
            minutesUsedToday = 0,
            cooldownRemainingMs = 0L,
            detoxRemainingMs = 0L,
            nowMs = cal1000.timeInMillis
        )
        assertEquals("08:00–17:00", infoNested.currentWindowRange)
        val expected1200 = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 22, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expected1200, infoNested.nextUnlockAtMs)

        // 3) Khóa cứng 24/7 (tắt lịch, chế độ gốc STRICT) -> hasAutoUnlock = false
        val strict247 = ScheduleStatusCalculator.compute(
            group = null,
            rules = mindfulRules.copy(mode = BlockMode.STRICT),
            schedule = overnightSchedule.copy(enabled = false),
            opensToday = 0,
            minutesUsedToday = 0,
            cooldownRemainingMs = 0L,
            detoxRemainingMs = 0L,
            nowMs = cal1000.timeInMillis
        )
        assertEquals("Cả ngày", strict247.currentWindowRange)
        assertFalse(strict247.hasAutoUnlock)
        assertNull(strict247.nextUnlockAtMs)

        // 4) Detox ưu tiên cao nhất
        val detoxMs = 3L * 3_600_000L
        val infoDetox = ScheduleStatusCalculator.compute(
            group = null,
            rules = mindfulRules,
            schedule = overnightSchedule,
            opensToday = 0,
            minutesUsedToday = 0,
            cooldownRemainingMs = 0L,
            detoxRemainingMs = detoxMs,
            nowMs = cal1000.timeInMillis
        )
        assertEquals("Đang Detox", infoDetox.currentWindowLabel)
        assertEquals(cal1000.timeInMillis + detoxMs, infoDetox.nextUnlockAtMs)

        // 5) Đang nghỉ cooldown trong khung Nhắc nhở
        val calOutside = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 22, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val infoCooldown = ScheduleStatusCalculator.compute(
            group = null,
            rules = mindfulRules,
            schedule = overnightSchedule.copy(enabled = false),
            opensToday = 1,
            minutesUsedToday = 5,
            cooldownRemainingMs = 10 * 60_000L,
            detoxRemainingMs = 0L,
            nowMs = calOutside.timeInMillis
        )
        assertEquals("Hết nghỉ giữa lượt", infoCooldown.nextUnlockLabel)
        assertEquals(calOutside.timeInMillis + 10 * 60_000L, infoCooldown.nextUnlockAtMs)

        // 6) Chạm hạn mức lượt mở ngày -> hẹn đặt lại 00:00 ngày mai
        val infoQuota = ScheduleStatusCalculator.compute(
            group = null,
            rules = mindfulRules,
            schedule = overnightSchedule.copy(enabled = false),
            opensToday = 3,
            minutesUsedToday = 5,
            cooldownRemainingMs = 0L,
            detoxRemainingMs = 0L,
            nowMs = calOutside.timeInMillis
        )
        assertEquals("Đặt lại lượt lúc", infoQuota.nextUnlockLabel)
        val expectedMidnight = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expectedMidnight, infoQuota.nextUnlockAtMs)

        // 7) Định dạng đếm ngược trực tiếp
        assertEquals("còn 45s", ScheduleStatusCalculator.formatLiveCountdown(45_000L))
        assertEquals("còn 4p 05s", ScheduleStatusCalculator.formatLiveCountdown(245_000L))
        assertEquals("còn 6g 30p 00s", ScheduleStatusCalculator.formatLiveCountdown(6 * 3_600_000L + 30 * 60_000L))
        assertEquals("còn 2n 4g", ScheduleStatusCalculator.formatLiveCountdown((2 * 24 + 4) * 3_600_000L))
    }

    @Test
    fun floatingWindowCloser_detectsBoundsAndCloseCandidatesSafely() {
        // Cửa sổ nổi điển hình (65% rộng × 55% cao)
        assertTrue(FloatingWindowCloser.isLikelyFloatingWindowBounds(120, 300, 820, 1620, 1080, 2400))
        // Ứng dụng toàn màn hình
        assertFalse(FloatingWindowCloser.isLikelyFloatingWindowBounds(0, 0, 1080, 2400, 1080, 2400))
        // View rất nhỏ (IME / thanh trạng thái)
        assertFalse(FloatingWindowCloser.isLikelyFloatingWindowBounds(0, 0, 1080, 110, 1080, 2400))

        // Nút đóng chuẩn của ColorOS Flexible Window
        assertTrue(
            FloatingWindowCloser.isCloseButtonCandidate(
                viewId = "com.oplus.flexiblewindow:id/zoom_close",
                contentDescription = null,
                text = null,
                isFloatingWindow = false
            )
        )
        assertTrue(
            FloatingWindowCloser.isCloseButtonCandidate(
                viewId = null,
                contentDescription = "Đóng",
                text = null,
                isFloatingWindow = true
            )
        )
        // Không bấm nhầm text nội dung trong app toàn màn hình
        assertFalse(
            FloatingWindowCloser.isCloseButtonCandidate(
                viewId = null,
                contentDescription = "Đóng",
                text = null,
                isFloatingWindow = false
            )
        )
        assertFalse(
            FloatingWindowCloser.isCloseButtonCandidate(
                viewId = null,
                contentDescription = "Đóng tài khoản",
                text = null,
                isFloatingWindow = true
            )
        )
    }
}
