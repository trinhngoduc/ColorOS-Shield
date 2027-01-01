package com.coloros.shield

import java.util.Calendar
import java.util.Locale

enum class BlockMode(val key: String) {
    MINDFUL("mindful"),
    STRICT("strict");

    companion object {
        fun fromKey(raw: String?): BlockMode {
            return if (raw == STRICT.key) STRICT else MINDFUL
        }
    }
}

enum class MonitoringMode(val key: String) {
    ACCESSIBILITY("accessibility"),
    USAGE_STATS("usage_stats");

    companion object {
        fun fromKey(raw: String?): MonitoringMode {
            return if (raw == USAGE_STATS.key) USAGE_STATS else ACCESSIBILITY
        }
    }
}

object MonitoringModeHelper {
    fun resolveEffectiveEngine(
        preferredMode: MonitoringMode,
        accessibilityConnected: Boolean,
        usageStatsGranted: Boolean,
        autoFallbackEnabled: Boolean,
        blockingEnabled: Boolean
    ): MonitoringMode? {
        if (!blockingEnabled) return null
        return when (preferredMode) {
            MonitoringMode.USAGE_STATS -> if (usageStatsGranted) MonitoringMode.USAGE_STATS else null
            MonitoringMode.ACCESSIBILITY -> when {
                accessibilityConnected -> MonitoringMode.ACCESSIBILITY
                autoFallbackEnabled && usageStatsGranted -> MonitoringMode.USAGE_STATS
                else -> null
            }
        }
    }

    fun isFailoverActive(
        preferredMode: MonitoringMode,
        accessibilityConnected: Boolean,
        usageStatsGranted: Boolean,
        autoFallbackEnabled: Boolean,
        blockingEnabled: Boolean
    ): Boolean {
        return preferredMode == MonitoringMode.ACCESSIBILITY &&
            !accessibilityConnected &&
            resolveEffectiveEngine(
                preferredMode = preferredMode,
                accessibilityConnected = accessibilityConnected,
                usageStatsGranted = usageStatsGranted,
                autoFallbackEnabled = autoFallbackEnabled,
                blockingEnabled = blockingEnabled
            ) == MonitoringMode.USAGE_STATS
    }
}

enum class WindowAction(val key: String, val shortLabel: String, val severity: Int) {
    ALLOW("allow", "Mở tự do", 0),
    MINDFUL("mindful", "Nhắc nhở", 1),
    STRICT("strict", "Chặn cứng", 2);

    companion object {
        fun fromKey(raw: String?, fallback: WindowAction = MINDFUL): WindowAction {
            return values().firstOrNull { it.key == raw } ?: fallback
        }
    }
}

data class ScreenZenRules(
    val mode: BlockMode,
    val basePauseSeconds: Int,
    val extraPausePerOpenSeconds: Int,
    val maxSessionMinutes: Int,
    val maxDailyOpensPerApp: Int,
    val maxDailyMinutesPerApp: Int,
    val cooldownMinutes: Int = 0
)

data class ScheduleWindow(
    val id: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val activeDays: Set<Int>,
    val strictDuringWindow: Boolean = false,
    val action: WindowAction = if (strictDuringWindow) WindowAction.STRICT else WindowAction.MINDFUL,
    val enabled: Boolean = true,
    val label: String = ""
) {
    val effectiveAction: WindowAction
        get() = action

    val isStrict: Boolean
        get() = action == WindowAction.STRICT
}

data class ScheduleConfig(
    val enabled: Boolean,
    val strictDuringSchedule: Boolean,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val activeDays: Set<Int>,
    val windows: List<ScheduleWindow> = emptyList(),
    val outsideAction: WindowAction = WindowAction.ALLOW
)

data class GroupContentRules(
    val blockYoutubeShorts: Boolean = false,
    val blockFacebookReels: Boolean = false,
    val blockInstagramReels: Boolean = false,
    val blockZaloVideo: Boolean = false,
    val blockShopeeVideo: Boolean = false,
    val blockWebFacebook: Boolean = false,
    val blockWebInstagram: Boolean = false,
    val blockWebTiktok: Boolean = false,
    val blockWebYoutubeShorts: Boolean = false,
    val action: ContentBlockAction = ContentBlockAction.BACK
) {
    fun hasInAppEnabled(): Boolean =
        blockYoutubeShorts || blockFacebookReels || blockInstagramReels || blockZaloVideo || blockShopeeVideo

    fun hasBuiltInWebEnabled(): Boolean =
        blockWebFacebook || blockWebInstagram || blockWebTiktok || blockWebYoutubeShorts

    fun hasAnyEnabled(): Boolean = hasInAppEnabled() || hasBuiltInWebEnabled()

    fun enabledInAppCount(): Int {
        var count = 0
        if (blockYoutubeShorts) count++
        if (blockFacebookReels) count++
        if (blockInstagramReels) count++
        if (blockZaloVideo) count++
        if (blockShopeeVideo) count++
        return count
    }

    fun enabledBuiltInWebCount(): Int {
        var count = 0
        if (blockWebFacebook) count++
        if (blockWebInstagram) count++
        if (blockWebTiktok) count++
        if (blockWebYoutubeShorts) count++
        return count
    }

    fun enabledTotalCount(): Int = enabledInAppCount() + enabledBuiltInWebCount()

    fun enabledForRuleKey(ruleKey: String): Boolean = when (ruleKey) {
        "app:youtube_shorts", "app:pure_tuber_shorts" -> blockYoutubeShorts
        "app:facebook_reels" -> blockFacebookReels
        "app:instagram_reels" -> blockInstagramReels
        "app:zalo_video" -> blockZaloVideo
        "app:shopee_video" -> blockShopeeVideo
        else -> false
    }

    fun matchesBuiltInWeb(host: String, path: String): String? {
        if (blockWebFacebook && ContentBlocker.matchRule(host, path, "facebook.com")) return "facebook.com"
        if (blockWebInstagram && ContentBlocker.matchRule(host, path, "instagram.com")) return "instagram.com"
        if (blockWebTiktok && ContentBlocker.matchRule(host, path, "tiktok.com")) return "tiktok.com"
        if (blockWebYoutubeShorts && ContentBlocker.matchRule(host, path, "youtube.com/shorts")) return "youtube.com/shorts"
        return null
    }

    fun disabledLabelsComparedTo(old: GroupContentRules): List<String> {
        val disabled = mutableListOf<String>()
        if (old.blockYoutubeShorts && !blockYoutubeShorts) disabled.add("YouTube/Pure Tuber Shorts")
        if (old.blockFacebookReels && !blockFacebookReels) disabled.add("Facebook Reels")
        if (old.blockInstagramReels && !blockInstagramReels) disabled.add("Instagram Reels")
        if (old.blockZaloVideo && !blockZaloVideo) disabled.add("Zalo Video")
        if (old.blockShopeeVideo && !blockShopeeVideo) disabled.add("Shopee Video")
        if (old.blockWebFacebook && !blockWebFacebook) disabled.add("Facebook trên web")
        if (old.blockWebInstagram && !blockWebInstagram) disabled.add("Instagram trên web")
        if (old.blockWebTiktok && !blockWebTiktok) disabled.add("TikTok trên web")
        if (old.blockWebYoutubeShorts && !blockWebYoutubeShorts) disabled.add("YouTube Shorts trên web")
        return disabled
    }

    fun shortInAppLabels(): List<String> = buildList {
        if (blockYoutubeShorts) add("YT Shorts")
        if (blockFacebookReels) add("FB Reels")
        if (blockInstagramReels) add("IG Reels")
        if (blockZaloVideo) add("Zalo Video")
        if (blockShopeeVideo) add("Shopee Video")
    }

    fun builtInWebDomains(): List<String> = buildList {
        if (blockWebFacebook) add("facebook.com")
        if (blockWebInstagram) add("instagram.com")
        if (blockWebTiktok) add("tiktok.com")
        if (blockWebYoutubeShorts) add("youtube.com/shorts")
    }
}

data class AppGroup(
    val id: String,
    val name: String,
    val colorKey: String,
    val enabled: Boolean,
    val packages: Set<String>,
    val rules: ScreenZenRules,
    val schedule: ScheduleConfig,
    val friction: GroupFrictionConfig = GroupFrictionConfig.defaultFor(FrictionLevel.MEDIUM),
    val pausedUntilMs: Long = 0L,
    val detoxUntilMs: Long = 0L,
    val blockedWebRules: Set<String> = emptySet(),
    val contentRules: GroupContentRules = GroupContentRules(),
    val emergencyBreak: EmergencyBreakConfig = EmergencyBreakConfig()
)

data class OverlayLaunchData(
    val packageName: String,
    val appLabel: String,
    val pauseSeconds: Int,
    val opensToday: Int,
    val maxDailyOpens: Int,
    val minutesUsedToday: Int,
    val maxDailyMinutes: Int,
    val maxGrantableMinutes: Int,
    val unlockAllowed: Boolean,
    val statusMessage: String,
    val promptText: String,
    val turnBacksToday: Int,
    val isPreviewMode: Boolean,
    val groupName: String = "",
    val scheduleInfo: OverlayScheduleInfo? = null,
    val floatingWindowNote: String? = null,
    val showDailyQuota: Boolean = true
)

data class UnlockEligibility(
    val allowed: Boolean,
    val maxGrantableMinutes: Int,
    val reason: String
)

data class ActiveSessionInfo(
    val packageName: String,
    val label: String,
    val expiresAtMs: Long
)

data class BlockLogEntry(
    val type: String, // "BLOCK" | "UNLOCK" | "TURN_BACK" | "FRICTION"
    val packageName: String,
    val label: String,
    val minutes: Int,
    val timestampMs: Long,
    val reason: String = ""
)

data class DailyStatPoint(
    val dateKey: String,
    val label: String,
    val turnBacks: Int,
    val minutesUsed: Int,
    val blocks: Int
)

object ScheduleHelper {

    val DAY_ORDER: List<Int> = listOf(
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
        Calendar.FRIDAY,
        Calendar.SATURDAY,
        Calendar.SUNDAY
    )

    fun effectiveWindows(config: ScheduleConfig): List<ScheduleWindow> {
        if (config.windows.isNotEmpty()) return config.windows
        return listOf(
            ScheduleWindow(
                id = "default",
                startHour = config.startHour,
                startMinute = config.startMinute,
                endHour = config.endHour,
                endMinute = config.endMinute,
                activeDays = config.activeDays,
                strictDuringWindow = config.strictDuringSchedule,
                action = if (config.strictDuringSchedule) WindowAction.STRICT else WindowAction.MINDFUL
            )
        )
    }

    fun windowDurationMinutes(window: ScheduleWindow): Int {
        val startMinutes = window.startHour.coerceIn(0, 23) * 60 + window.startMinute.coerceIn(0, 59)
        val endMinutes = window.endHour.coerceIn(0, 23) * 60 + window.endMinute.coerceIn(0, 59)
        return when {
            startMinutes == endMinutes -> 1440
            startMinutes < endMinutes -> endMinutes - startMinutes
            else -> (1440 - startMinutes) + endMinutes
        }
    }

    fun isOvernightWindow(window: ScheduleWindow): Boolean {
        val startMinutes = window.startHour.coerceIn(0, 23) * 60 + window.startMinute.coerceIn(0, 59)
        val endMinutes = window.endHour.coerceIn(0, 23) * 60 + window.endMinute.coerceIn(0, 59)
        return startMinutes > endMinutes
    }

    /**
     * Khung qua đêm kéo dài hơn 12 giờ (ví dụ 18:45 → 17:30 = 22g45p) thường do người dùng
     * chọn ngược giờ bắt đầu và kết thúc thay vì đặt khung ngủ qua đêm thông thường (22:00 → 07:00 = 9g).
     */
    fun isSuspiciousOvernight(window: ScheduleWindow): Boolean {
        return isOvernightWindow(window) && windowDurationMinutes(window) > 12 * 60
    }

    fun reversedDurationMinutes(window: ScheduleWindow): Int {
        val startMinutes = window.startHour.coerceIn(0, 23) * 60 + window.startMinute.coerceIn(0, 59)
        val endMinutes = window.endHour.coerceIn(0, 23) * 60 + window.endMinute.coerceIn(0, 59)
        return if (startMinutes > endMinutes) startMinutes - endMinutes else 0
    }

    fun isWithinWindow(window: ScheduleWindow, calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!window.enabled || window.activeDays.isEmpty()) return false

        val nowMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val startMinutes = window.startHour * 60 + window.startMinute
        val endMinutes = window.endHour * 60 + window.endMinute
        val today = calendar.get(Calendar.DAY_OF_WEEK)

        if (startMinutes == endMinutes) {
            return window.activeDays.contains(today)
        }

        return if (startMinutes < endMinutes) {
            window.activeDays.contains(today) && nowMinutes in startMinutes until endMinutes
        } else {
            val yesterday = if (today == Calendar.SUNDAY) Calendar.SATURDAY else today - 1
            (nowMinutes >= startMinutes && window.activeDays.contains(today)) ||
                (nowMinutes < endMinutes && window.activeDays.contains(yesterday))
        }
    }

    /**
     * Xác định hành động đang áp dụng tại một thời điểm:
     * - Khi trùng khung giờ: khung ngắn hơn (cụ thể hơn, ví dụ nghỉ trưa 12h–13h lồng trong giờ làm 8h–17h) sẽ thắng.
     * - Nếu 2 khung bằng thời lượng: ưu tiên mức chặt hơn (STRICT > MINDFUL > ALLOW).
     */
    fun resolveActionAt(
        config: ScheduleConfig,
        baseMode: BlockMode = BlockMode.MINDFUL,
        calendar: Calendar = Calendar.getInstance()
    ): WindowAction {
        if (!config.enabled) {
            return if (baseMode == BlockMode.STRICT) WindowAction.STRICT else WindowAction.MINDFUL
        }
        val matching = effectiveWindows(config).filter { isWithinWindow(it, calendar) }
        if (matching.isEmpty()) return config.outsideAction
        val winner = matching.minWithOrNull(
            compareBy<ScheduleWindow> { windowDurationMinutes(it) }
                .thenByDescending { it.action.severity }
        )
        return winner?.action ?: config.outsideAction
    }

    fun resolveActionAt(group: AppGroup, calendar: Calendar = Calendar.getInstance()): WindowAction {
        return resolveActionAt(group.schedule, group.rules.mode, calendar)
    }

    fun isWithinSchedule(config: ScheduleConfig, calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!config.enabled) return true
        return resolveActionAt(config, BlockMode.MINDFUL, calendar) != WindowAction.ALLOW
    }

    fun isStrictNow(config: ScheduleConfig, calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!config.enabled) return false
        return resolveActionAt(config, BlockMode.MINDFUL, calendar) == WindowAction.STRICT
    }

    /**
     * Trả về true nếu nhóm đang thực sự khóa cứng ngay lúc này (do Detox hoặc do lịch/chế độ Chặn cứng).
     * Khi true, mọi phiên mở tạm (timed session) cũ đều phải bị thu hồi ngay, không được phép lọt qua.
     */
    fun isGroupStrictEnforcedNow(group: AppGroup, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (GroupTimerHelper.isDetoxActiveNow(group, nowMs)) return true
        if (!group.enabled || GroupTimerHelper.isPausedNow(group, nowMs)) return false
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        return resolveActionAt(group, calendar) == WindowAction.STRICT
    }

    /**
     * Liệt kê TẤT CẢ các nhóm đang có hiệu lực với ứng dụng tại thời điểm nowMs,
     * sắp xếp từ chặt nhất -> nhẹ nhất: Detox > Chặn cứng > Nhắc nhở.
     */
    fun findAllActiveGroupsForPackage(
        groups: List<AppGroup>,
        packageName: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<AppGroup> {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val activeMatches = mutableListOf<Pair<Int, AppGroup>>()
        for (group in groups) {
            if (!group.packages.contains(packageName)) continue
            val rank = when {
                GroupTimerHelper.isDetoxActiveNow(group, nowMs) -> 3
                !group.enabled || GroupTimerHelper.isPausedNow(group, nowMs) -> continue
                else -> when (resolveActionAt(group, calendar)) {
                    WindowAction.STRICT -> 2
                    WindowAction.MINDFUL -> 1
                    WindowAction.ALLOW -> continue
                }
            }
            activeMatches.add(rank to group)
        }
        return activeMatches.sortedWith(
            compareByDescending<Pair<Int, AppGroup>> { it.first }
                .thenByDescending { ProtectionChangeEvaluator.computeGroupStrictnessScore(it.second) }
        ).map { it.second }
    }

    /**
     * Khi 1 ứng dụng nằm trong nhiều nhóm (ví dụ sau khi sao chép nhóm để đặt lịch sáng/tối riêng),
     * luôn ưu tiên nhóm đang có hiệu lực CHẶT NHẤT: Detox > Chặn cứng > Nhắc nhở.
     */
    fun findEffectiveActiveGroup(
        groups: List<AppGroup>,
        packageName: String,
        nowMs: Long = System.currentTimeMillis()
    ): AppGroup? {
        return findAllActiveGroupsForPackage(groups, packageName, nowMs).firstOrNull()
    }

    private fun groupActiveRank(group: AppGroup, nowMs: Long, calendar: Calendar): Int? {
        return when {
            GroupTimerHelper.isDetoxActiveNow(group, nowMs) -> 3
            !group.enabled || GroupTimerHelper.isPausedNow(group, nowMs) -> null
            else -> when (resolveActionAt(group, calendar)) {
                WindowAction.STRICT -> 2
                WindowAction.MINDFUL -> 1
                WindowAction.ALLOW -> null
            }
        }
    }

    /**
     * Liệt kê các nhóm đang có hiệu lực với tên miền/đường dẫn web tại thời điểm nowMs
     * (gồm cả 4 công tắc web có sẵn lẫn danh sách tên miền tự thêm trong từng nhóm),
     * sắp xếp từ chặt nhất -> nhẹ nhất: Detox > Chặn cứng > Nhắc nhở.
     */
    fun findAllActiveGroupsForWebRule(
        groups: List<AppGroup>,
        host: String,
        path: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<Pair<AppGroup, String>> {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val activeMatches = mutableListOf<Triple<Int, AppGroup, String>>()
        for (group in groups) {
            val matchedRule = group.contentRules.matchesBuiltInWeb(host, path)
                ?: group.blockedWebRules.firstOrNull { rule -> ContentBlocker.matchRule(host, path, rule) }
                ?: continue
            val rank = groupActiveRank(group, nowMs, calendar) ?: continue
            activeMatches.add(Triple(rank, group, matchedRule))
        }
        return activeMatches.sortedWith(
            compareByDescending<Triple<Int, AppGroup, String>> { it.first }
                .thenByDescending { ProtectionChangeEvaluator.computeGroupStrictnessScore(it.second) }
        ).map { it.second to it.third }
    }

    fun findEffectiveActiveGroupForWebRule(
        groups: List<AppGroup>,
        host: String,
        path: String,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<AppGroup, String>? {
        return findAllActiveGroupsForWebRule(groups, host, path, nowMs).firstOrNull()
    }

    /**
     * Liệt kê các nhóm đang có hiệu lực với 1 luật nội dung ngắn trong app (vd: "app:facebook_reels"),
     * sắp xếp từ chặt nhất -> nhẹ nhất: Detox > Chặn cứng > Nhắc nhở.
     */
    fun findAllActiveGroupsForContentRule(
        groups: List<AppGroup>,
        ruleKey: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<AppGroup> {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val activeMatches = mutableListOf<Pair<Int, AppGroup>>()
        for (group in groups) {
            if (!group.contentRules.enabledForRuleKey(ruleKey)) continue
            val rank = groupActiveRank(group, nowMs, calendar) ?: continue
            activeMatches.add(rank to group)
        }
        return activeMatches.sortedWith(
            compareByDescending<Pair<Int, AppGroup>> { it.first }
                .thenByDescending { ProtectionChangeEvaluator.computeGroupStrictnessScore(it.second) }
        ).map { it.second }
    }

    fun findEffectiveActiveGroupForContentRule(
        groups: List<AppGroup>,
        ruleKey: String,
        nowMs: Long = System.currentTimeMillis()
    ): AppGroup? {
        return findAllActiveGroupsForContentRule(groups, ruleKey, nowMs).firstOrNull()
    }

    /**
     * Tổng hợp cấu hình quét nội dung ngắn trong app từ TẤT CẢ các nhóm đang có hiệu lực lúc nowMs.
     * Tất cả cờ web đều để false vì toàn bộ luật web (cả công tắc sẵn lẫn tự thêm) đi qua
     * findEffectiveActiveGroupForWebRule để áp dụng đúng lịch/chế độ/action của từng nhóm.
     */
    fun buildEffectiveContentConfig(
        groups: List<AppGroup>,
        nowMs: Long = System.currentTimeMillis()
    ): ContentBlockConfig {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        var ytShorts = false
        var fbReels = false
        var igReels = false
        var zaloVideo = false
        var shopeeVideo = false
        for (group in groups) {
            val rules = group.contentRules
            if (!rules.hasInAppEnabled()) continue
            if (groupActiveRank(group, nowMs, calendar) == null) continue
            if (rules.blockYoutubeShorts) ytShorts = true
            if (rules.blockFacebookReels) fbReels = true
            if (rules.blockInstagramReels) igReels = true
            if (rules.blockZaloVideo) zaloVideo = true
            if (rules.blockShopeeVideo) shopeeVideo = true
        }
        return ContentBlockConfig(
            blockYoutubeShorts = ytShorts,
            blockFacebookReels = fbReels,
            blockInstagramReels = igReels,
            blockZaloVideo = zaloVideo,
            blockShopeeVideo = shopeeVideo
        )
    }

    fun monitoredInAppPackagesFor(groups: List<AppGroup>): Set<String> {
        val packages = mutableSetOf<String>()
        for (group in groups) {
            val rules = group.contentRules
            if (rules.blockYoutubeShorts) {
                packages.addAll(ContentBlocker.YOUTUBE_PACKAGES)
                packages.addAll(ContentBlocker.PURE_TUBER_PACKAGES)
            }
            if (rules.blockFacebookReels) packages.addAll(ContentBlocker.FACEBOOK_PACKAGES)
            if (rules.blockInstagramReels) packages.addAll(ContentBlocker.INSTAGRAM_PACKAGES)
            if (rules.blockZaloVideo) packages.addAll(ContentBlocker.ZALO_PACKAGES)
            if (rules.blockShopeeVideo) packages.addAll(ContentBlocker.SHOPEE_PACKAGES)
        }
        return packages
    }

    /**
     * Gộp quy tắc chặt nhất từ mọi nhóm Nhắc nhở đang cùng hiệu lực trên 1 ứng dụng,
     * để không bao giờ bị rơi mất cooldown, giới hạn phút/ngày hoặc số lần mở/ngày của nhóm còn lại.
     */
    fun combineActiveRules(activeGroups: List<AppGroup>, nowMs: Long = System.currentTimeMillis()): ScreenZenRules? {
        if (activeGroups.isEmpty()) return null
        val winner = activeGroups.first()
        if (activeGroups.size == 1 || isGroupStrictEnforcedNow(winner, nowMs)) {
            return winner.rules
        }
        fun tightestPositiveCap(values: List<Int>): Int {
            val positives = values.filter { it > 0 }
            return positives.minOrNull() ?: 0
        }
        return ScreenZenRules(
            mode = BlockMode.MINDFUL,
            basePauseSeconds = activeGroups.maxOf { it.rules.basePauseSeconds },
            extraPausePerOpenSeconds = activeGroups.maxOf { it.rules.extraPausePerOpenSeconds },
            maxSessionMinutes = activeGroups.minOf { it.rules.maxSessionMinutes.coerceAtLeast(1) },
            maxDailyOpensPerApp = tightestPositiveCap(activeGroups.map { it.rules.maxDailyOpensPerApp }),
            maxDailyMinutesPerApp = tightestPositiveCap(activeGroups.map { it.rules.maxDailyMinutesPerApp }),
            cooldownMinutes = activeGroups.maxOf { it.rules.cooldownMinutes }
        )
    }

    fun formatTime(hour: Int, minute: Int): String {
        return String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    }

    fun formatWindowRange(window: ScheduleWindow): String {
        return "${formatTime(window.startHour, window.startMinute)}–${formatTime(window.endHour, window.endMinute)}"
    }

    fun formatDaysShort(days: Set<Int>): String {
        if (days.isEmpty()) return "Chưa chọn ngày"
        if (days.size == 7) return "Hằng ngày"
        val weekdays = setOf(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY
        )
        val weekend = setOf(Calendar.SATURDAY, Calendar.SUNDAY)
        if (days == weekdays) return "T2–T6"
        if (days == weekend) return "T7, CN"
        return DAY_ORDER.filter { days.contains(it) }.joinToString(", ") { day ->
            when (day) {
                Calendar.MONDAY -> "T2"
                Calendar.TUESDAY -> "T3"
                Calendar.WEDNESDAY -> "T4"
                Calendar.THURSDAY -> "T5"
                Calendar.FRIDAY -> "T6"
                Calendar.SATURDAY -> "T7"
                Calendar.SUNDAY -> "CN"
                else -> ""
            }
        }
    }

    fun formatRulesSummary(rules: ScreenZenRules): String {
        if (rules.mode == BlockMode.STRICT) {
            return "Khóa hoàn toàn khi quy tắc có hiệu lực — không cho mở tạm thời."
        }
        val parts = mutableListOf<String>()
        if (rules.basePauseSeconds > 0) {
            val extra = if (rules.extraPausePerOpenSeconds > 0) " (+${rules.extraPausePerOpenSeconds}s mỗi lần mở)" else ""
            parts.add("Chờ ${rules.basePauseSeconds}s$extra")
        } else if (rules.extraPausePerOpenSeconds > 0) {
            parts.add("Tăng chờ +${rules.extraPausePerOpenSeconds}s mỗi lần mở")
        } else {
            parts.add("Không bắt chờ")
        }
        parts.add("tối đa ${rules.maxSessionMinutes}p/lần")
        if (rules.cooldownMinutes > 0) {
            parts.add("nghỉ ${rules.cooldownMinutes}p giữa 2 lần")
        }
        val caps = mutableListOf<String>()
        if (rules.maxDailyOpensPerApp > 0) caps.add("${rules.maxDailyOpensPerApp} lần/ngày")
        if (rules.maxDailyMinutesPerApp > 0) caps.add("${rules.maxDailyMinutesPerApp}p/ngày")
        if (caps.isNotEmpty()) {
            parts.add("giới hạn ${caps.joinToString(" · ")}")
        } else {
            parts.add("không giới hạn ngày")
        }
        return parts.joinToString(" · ") + "."
    }

    fun formatScheduleSummary(config: ScheduleConfig): String {
        if (!config.enabled) return "Cả ngày"
        val list = effectiveWindows(config).filter { it.enabled }
        if (list.isEmpty()) return "Ngoài giờ: ${config.outsideAction.shortLabel}"
        val allowOnly = config.outsideAction != WindowAction.ALLOW && list.all { it.action == WindowAction.ALLOW }
        val prefix = if (allowOnly) "Nghỉ " else ""
        return when (list.size) {
            1 -> "$prefix${formatWindowRange(list[0])}"
            2 -> "$prefix${list.size} khung · ${formatWindowRange(list[0])}, ${formatWindowRange(list[1])}"
            else -> "$prefix${list.size} khung · ${formatWindowRange(list[0])} +${list.size - 1}"
        }
    }

    /**
     * Bản đồ 10.080 phút trong tuần (7 × 1440): trả về severity hiệu lực (0=ALLOW, 1=MINDFUL, 2=STRICT).
     * Dùng để vẽ timeline 24h và kiểm tra chính xác xem chỉnh lịch là "siết" hay "nới".
     */
    fun computeWeeklyActionMap(config: ScheduleConfig, baseMode: BlockMode = BlockMode.MINDFUL): IntArray {
        val total = 7 * 1440
        val actions = IntArray(total)
        val durations = IntArray(total) { Int.MAX_VALUE }

        if (!config.enabled) {
            actions.fill(if (baseMode == BlockMode.STRICT) WindowAction.STRICT.severity else WindowAction.MINDFUL.severity)
            return actions
        }

        actions.fill(config.outsideAction.severity)

        fun applyMinute(idx: Int, dur: Int, sev: Int) {
            if (dur < durations[idx] || (dur == durations[idx] && sev > actions[idx])) {
                durations[idx] = dur
                actions[idx] = sev
            }
        }

        for (win in effectiveWindows(config)) {
            if (!win.enabled || win.activeDays.isEmpty()) continue
            val startMin = win.startHour.coerceIn(0, 23) * 60 + win.startMinute.coerceIn(0, 59)
            val endMin = win.endHour.coerceIn(0, 23) * 60 + win.endMinute.coerceIn(0, 59)
            val dur = windowDurationMinutes(win)
            val sev = win.action.severity

            for (dayIdx in 0..6) {
                val calDay = DAY_ORDER[dayIdx]
                if (!win.activeDays.contains(calDay)) continue
                val dayOffset = dayIdx * 1440
                when {
                    startMin == endMin -> {
                        for (m in 0 until 1440) applyMinute(dayOffset + m, dur, sev)
                    }
                    startMin < endMin -> {
                        for (m in startMin until endMin) applyMinute(dayOffset + m, dur, sev)
                    }
                    else -> {
                        for (m in startMin until 1440) applyMinute(dayOffset + m, dur, sev)
                        val nextDayOffset = ((dayIdx + 1) % 7) * 1440
                        for (m in 0 until endMin) applyMinute(nextDayOffset + m, dur, sev)
                    }
                }
            }
        }
        return actions
    }

    fun computeDayTimeline(
        config: ScheduleConfig,
        baseMode: BlockMode = BlockMode.MINDFUL,
        dayOfWeek: Int = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
    ): IntArray {
        val weekly = computeWeeklyActionMap(config, baseMode)
        val dayIdx = DAY_ORDER.indexOf(dayOfWeek).takeIf { it >= 0 } ?: 0
        return weekly.copyOfRange(dayIdx * 1440, (dayIdx + 1) * 1440)
    }

    fun formatDurationHoursMinutes(totalMinutes: Int): String {
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h > 0 && m > 0 -> "${h}g${m}p"
            h > 0 -> "${h}g"
            else -> "${m}p"
        }
    }

    fun summarizeDayTimeline(dayActions: IntArray, nowAction: WindowAction? = null): String {
        var allowMin = 0
        var mindfulMin = 0
        var strictMin = 0
        for (sev in dayActions) {
            when (sev) {
                WindowAction.ALLOW.severity -> allowMin++
                WindowAction.STRICT.severity -> strictMin++
                else -> mindfulMin++
            }
        }
        val parts = mutableListOf<String>()
        if (allowMin > 0) parts.add("Tự do ${formatDurationHoursMinutes(allowMin)}")
        if (mindfulMin > 0) parts.add("Nhắc nhở ${formatDurationHoursMinutes(mindfulMin)}")
        if (strictMin > 0) parts.add("Khóa cứng ${formatDurationHoursMinutes(strictMin)}")
        val base = "Hôm nay: ${parts.joinToString(" · ")}"
        return if (nowAction != null) "$base\nHiện tại: ${nowAction.shortLabel}" else base
    }

    fun detectOverlappingWindowIds(windows: List<ScheduleWindow>): Set<String> {
        val enabled = windows.filter { it.enabled && it.activeDays.isNotEmpty() }
        if (enabled.size < 2) return emptySet()
        val overlapping = mutableSetOf<String>()
        val perWin = enabled.map { win ->
            val mask = BooleanArray(7 * 1440)
            val startMin = win.startHour.coerceIn(0, 23) * 60 + win.startMinute.coerceIn(0, 59)
            val endMin = win.endHour.coerceIn(0, 23) * 60 + win.endMinute.coerceIn(0, 59)
            for (dayIdx in 0..6) {
                if (!win.activeDays.contains(DAY_ORDER[dayIdx])) continue
                val off = dayIdx * 1440
                when {
                    startMin == endMin -> for (m in 0 until 1440) mask[off + m] = true
                    startMin < endMin -> for (m in startMin until endMin) mask[off + m] = true
                    else -> {
                        for (m in startMin until 1440) mask[off + m] = true
                        val nextOff = ((dayIdx + 1) % 7) * 1440
                        for (m in 0 until endMin) mask[nextOff + m] = true
                    }
                }
            }
            win.id to mask
        }
        for (i in perWin.indices) {
            for (j in i + 1 until perWin.size) {
                val (idA, maskA) = perWin[i]
                val (idB, maskB) = perWin[j]
                for (k in maskA.indices) {
                    if (maskA[k] && maskB[k]) {
                        overlapping.add(idA)
                        overlapping.add(idB)
                        break
                    }
                }
            }
        }
        return overlapping
    }

    /**
     * Kiểm tra xem trong tuần (7 × 1440 phút) có ít nhất 1 khoảng KHÔNG bị khóa cứng hay không.
     * Dùng để tránh người dùng vô tình tự nhốt vĩnh viễn không thể chỉnh lại cài đặt.
     */
    fun hasAnyNonStrictMinute(config: ScheduleConfig, baseMode: BlockMode = BlockMode.MINDFUL): Boolean {
        if (!config.enabled) return false
        val map = computeWeeklyActionMap(config, baseMode)
        return map.any { it < WindowAction.STRICT.severity }
    }

    /**
     * Tương thích ngược: trả về (covered, strict) cho các nơi gọi cũ.
     */
    fun computeWeeklyCoverage(config: ScheduleConfig): Pair<BooleanArray, BooleanArray> {
        val map = computeWeeklyActionMap(config, BlockMode.MINDFUL)
        val covered = BooleanArray(map.size) { map[it] >= WindowAction.MINDFUL.severity }
        val strict = BooleanArray(map.size) { map[it] >= WindowAction.STRICT.severity }
        return Pair(covered, strict)
    }

    /**
     * Tìm mốc chuyển trạng thái khung giờ tiếp theo (cả bắt đầu lẫn kết thúc khung,
     * để khi hết giờ nghỉ trưa ALLOW dịch vụ tự đánh thức khóa lại ngay!).
     */
    fun findNextWindowStartMs(groups: List<AppGroup>, nowMs: Long = System.currentTimeMillis()): Long? {
        var bestMs: Long? = null
        val baseCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        for (group in groups) {
            if (!group.enabled || !group.schedule.enabled) continue
            if (GroupTimerHelper.isPausedNow(group, nowMs)) continue
            for (win in effectiveWindows(group.schedule)) {
                if (!win.enabled || win.activeDays.isEmpty()) continue
                val isAllDay = win.startHour == win.endHour && win.startMinute == win.endMinute
                val isOvernight = (win.endHour * 60 + win.endMinute) < (win.startHour * 60 + win.startMinute)
                for (dayOffset in -1..7) {
                    val startCal = (baseCal.clone() as Calendar).apply {
                        add(Calendar.DAY_OF_YEAR, dayOffset)
                        set(Calendar.HOUR_OF_DAY, if (isAllDay) 0 else win.startHour)
                        set(Calendar.MINUTE, if (isAllDay) 0 else win.startMinute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (win.activeDays.contains(startCal.get(Calendar.DAY_OF_WEEK))) {
                        val ms = startCal.timeInMillis
                        if (ms > nowMs && (bestMs == null || ms < bestMs!!)) bestMs = ms
                        if (!isAllDay) {
                            val endCal = (startCal.clone() as Calendar).apply {
                                if (isOvernight) add(Calendar.DAY_OF_YEAR, 1)
                                set(Calendar.HOUR_OF_DAY, win.endHour)
                                set(Calendar.MINUTE, win.endMinute)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            val endMs = endCal.timeInMillis
                            if (endMs > nowMs && (bestMs == null || endMs < bestMs!!)) bestMs = endMs
                        }
                    }
                }
            }
        }
        return bestMs
    }
}

data class GroupChangeEvaluation(
    val weakeningReasons: List<String>
) {
    val requiresFriction: Boolean
        get() = weakeningReasons.isNotEmpty()
}

/**
 * Bộ đánh giá thay đổi "tinh tế":
 * - Siết chặt hơn (thêm app, thêm khung giờ, bật khóa cứng, giảm phút/phiên, tăng giờ chờ...) -> MIỄN MA SÁT (cho phép ngay cả khi Detox).
 * - Nới lỏng hơn (bỏ app, thu hẹp/xóa khung giờ, đổi Chặn cứng -> Nhắc nhở, tăng hạn mức, hạ ma sát...) -> BẮT QUA MA SÁT (chặn khi đang Detox).
 */
object ProtectionChangeEvaluator {

    private fun isLimitLoosened(oldLimit: Int, newLimit: Int): Boolean {
        if (oldLimit <= 0) return false // Trước đó vốn đã không giới hạn
        if (newLimit <= 0) return true  // Chuyển từ có giới hạn -> không giới hạn
        return newLimit > oldLimit
    }

    fun evaluateGroupEdit(
        oldGroup: AppGroup,
        newGroup: AppGroup,
        appLabels: Map<String, String> = emptyMap()
    ): GroupChangeEvaluation {
        val reasons = mutableListOf<String>()

        // Nếu nhóm trước đó vốn đã tắt và vẫn tắt -> chỉ đang cấu hình trước, không cần ma sát.
        if (!oldGroup.enabled && !newGroup.enabled) {
            return GroupChangeEvaluation(emptyList())
        }

        // 1. Tắt nhóm đang bật
        if (oldGroup.enabled && !newGroup.enabled) {
            reasons.add("Tạm tắt bảo vệ cho nhóm")
        }

        // 2. Bỏ bớt ứng dụng khỏi nhóm (thêm ứng dụng luôn được phép miễn phí!)
        val removedPkgs = oldGroup.packages - newGroup.packages
        if (removedPkgs.isNotEmpty()) {
            val preview = removedPkgs.take(3).joinToString(", ") { appLabels[it] ?: it }
            val extra = if (removedPkgs.size > 3) " +${removedPkgs.size - 3}" else ""
            reasons.add("Gỡ ${removedPkgs.size} ứng dụng khỏi nhóm ($preview$extra)")
        }

        // 2b. Bỏ bớt trang web khỏi nhóm (thêm trang web luôn miễn phí!)
        val removedWebRules = oldGroup.blockedWebRules - newGroup.blockedWebRules
        if (removedWebRules.isNotEmpty()) {
            val preview = removedWebRules.take(3).joinToString(", ")
            val extra = if (removedWebRules.size > 3) " +${removedWebRules.size - 3}" else ""
            reasons.add("Gỡ ${removedWebRules.size} trang web khỏi nhóm ($preview$extra)")
        }

        // 2c. Tắt các mục chặn nội dung ngắn / web đang bật trong nhóm (bật thêm luôn miễn phí!)
        val disabledContent = newGroup.contentRules.disabledLabelsComparedTo(oldGroup.contentRules)
        if (disabledContent.isNotEmpty()) {
            val preview = disabledContent.take(3).joinToString(", ")
            val extra = if (disabledContent.size > 3) " +${disabledContent.size - 3}" else ""
            reasons.add("Tắt ${disabledContent.size} mục chặn Shorts/Reels/Web ($preview$extra)")
        }

        // 3. Chế độ xử lý (STRICT -> MINDFUL là nới lỏng; MINDFUL -> STRICT luôn miễn phí)
        val oldMode = oldGroup.rules.mode
        val newMode = newGroup.rules.mode
        if (oldMode == BlockMode.STRICT && newMode == BlockMode.MINDFUL) {
            reasons.add("Đổi từ Chặn cứng sang Nhắc nhở")
        }

        // 4. Quy tắc nhắc nhở (chỉ so sánh khi nhóm đang ở hoặc chuyển sang Nhắc nhở)
        if (oldMode == BlockMode.MINDFUL && newMode == BlockMode.MINDFUL) {
            if (newGroup.rules.basePauseSeconds < oldGroup.rules.basePauseSeconds) {
                reasons.add("Giảm chờ đầu (${oldGroup.rules.basePauseSeconds}s → ${newGroup.rules.basePauseSeconds}s)")
            }
            if (newGroup.rules.extraPausePerOpenSeconds < oldGroup.rules.extraPausePerOpenSeconds) {
                reasons.add("Giảm cộng giây mỗi lần (${oldGroup.rules.extraPausePerOpenSeconds}s → ${newGroup.rules.extraPausePerOpenSeconds}s)")
            }
            if (newGroup.rules.maxSessionMinutes > oldGroup.rules.maxSessionMinutes) {
                reasons.add("Tăng tối đa mỗi phiên (${oldGroup.rules.maxSessionMinutes}p → ${newGroup.rules.maxSessionMinutes}p)")
            }
            if (isLimitLoosened(oldGroup.rules.maxDailyOpensPerApp, newGroup.rules.maxDailyOpensPerApp)) {
                val newText = if (newGroup.rules.maxDailyOpensPerApp == 0) "không giới hạn" else "${newGroup.rules.maxDailyOpensPerApp} lần"
                reasons.add("Nới số lần mở/ngày (${oldGroup.rules.maxDailyOpensPerApp} → $newText)")
            }
            if (isLimitLoosened(oldGroup.rules.maxDailyMinutesPerApp, newGroup.rules.maxDailyMinutesPerApp)) {
                val newText = if (newGroup.rules.maxDailyMinutesPerApp == 0) "không giới hạn" else "${newGroup.rules.maxDailyMinutesPerApp}p"
                reasons.add("Nới ngân sách phút/ngày (${oldGroup.rules.maxDailyMinutesPerApp}p → $newText)")
            }
            if (newGroup.rules.cooldownMinutes < oldGroup.rules.cooldownMinutes) {
                reasons.add("Giảm thời gian nghỉ giữa 2 lần (${oldGroup.rules.cooldownMinutes}p → ${newGroup.rules.cooldownMinutes}p)")
            }
        }

        // 5. Lịch khung giờ (so sánh chính xác từng phút trong tuần theo mức độ nghiêm ngặt!)
        val oldMap = ScheduleHelper.computeWeeklyActionMap(oldGroup.schedule, oldGroup.rules.mode)
        val newMap = ScheduleHelper.computeWeeklyActionMap(newGroup.schedule, newGroup.rules.mode)
        var loosenedMinutes = 0
        var lostStrictMinutes = 0
        for (i in oldMap.indices) {
            if (newMap[i] < oldMap[i]) {
                loosenedMinutes++
                if (oldMap[i] >= WindowAction.STRICT.severity) lostStrictMinutes++
            }
        }
        if (lostStrictMinutes > 0) {
            reasons.add("Giảm hoặc mở rộng giờ nghỉ trong thời gian khóa cứng")
        } else if (loosenedMinutes > 0) {
            reasons.add(
                if (!oldGroup.schedule.enabled && newGroup.schedule.enabled) {
                    "Chuyển sang lịch có giờ mở tự do (trước đó chặn cả ngày)"
                } else {
                    "Thu hẹp thời gian chặn hoặc tăng giờ nghỉ"
                }
            )
        }

        // 6. Cài đặt Khóa ma sát (tinh tế: nâng cấp preset cao hơn không báo lỗi giả khi đổi Toán <-> Cam kết)
        val oldF = oldGroup.friction
        val newF = newGroup.friction
        val isPresetUpgrade = newF.level.severity > oldF.level.severity &&
            FrictionLogic.computeScore(newF) > FrictionLogic.computeScore(oldF)

        if (oldF.lockDuringStrictSchedule && !newF.lockDuringStrictSchedule) {
            reasons.add("Tắt khóa chống sửa trong giờ chặn cứng")
        }
        if (oldF.requireReason && !newF.requireReason) {
            reasons.add("Tắt bước nhập lý do")
        }
        if (oldF.requireFinalConfirm && !newF.requireFinalConfirm) {
            reasons.add("Tắt bước hỏi xác nhận lần cuối")
        }
        if (!isPresetUpgrade) {
            if (FrictionLogic.computeScore(newF) < FrictionLogic.computeScore(oldF)) {
                reasons.add("Hạ mức độ khó Khóa ma sát")
            } else {
                if (newF.waitSeconds < oldF.waitSeconds) {
                    reasons.add("Giảm thời gian chờ Bước 1 (${oldF.waitSeconds}s → ${newF.waitSeconds}s)")
                }
                if (oldF.requireReason && newF.requireReason && newF.minReasonLength < oldF.minReasonLength) {
                    reasons.add("Giảm độ dài lý do tối thiểu (${oldF.minReasonLength} → ${newF.minReasonLength})")
                }
                if (oldF.requireFinalConfirm && newF.requireFinalConfirm && newF.finalConfirmWaitSeconds < oldF.finalConfirmWaitSeconds) {
                    reasons.add("Giảm thời gian chờ xác nhận cuối (${oldF.finalConfirmWaitSeconds}s → ${newF.finalConfirmWaitSeconds}s)")
                }
            }
        }

        // 7. Cài đặt Nghỉ khẩn cấp riêng của nhóm
        val emergencyWeakening = EmergencyBreakLogic.detectWeakeningReasons(
            oldGroup.emergencyBreak,
            newGroup.emergencyBreak
        )
        for (reason in emergencyWeakening) {
            reasons.add("Nghỉ khẩn cấp: $reason")
        }

        return GroupChangeEvaluation(reasons)
    }

    /**
     * Trả về độ nghiêm ngặt tổng quát để biết việc chuyển 1 app từ nhóm nguồn -> nhóm đích
     * là "siết thêm" (miễn phí) hay "nới lỏng" (cần ma sát theo nhóm nguồn).
     */
    fun computeGroupStrictnessScore(group: AppGroup): Int {
        if (!group.enabled) return 0
        var score = 100 + FrictionLogic.computeScore(group.friction)
        if (group.rules.mode == BlockMode.STRICT) {
            score += 500
        } else {
            score += group.rules.basePauseSeconds * 3
            score += group.rules.cooldownMinutes * 2
            score += (120 - group.rules.maxSessionMinutes.coerceIn(1, 120))
            if (group.rules.maxDailyMinutesPerApp > 0) {
                score += 80 + (480 - group.rules.maxDailyMinutesPerApp.coerceIn(1, 480)) / 6
            }
            if (group.rules.maxDailyOpensPerApp > 0) {
                score += 60 + (99 - group.rules.maxDailyOpensPerApp.coerceIn(1, 99))
            }
        }
        if (!group.schedule.enabled) {
            score += 120
        } else {
            val (cov, strict) = ScheduleHelper.computeWeeklyCoverage(group.schedule)
            val covHours = cov.count { it } / 60
            val strictHours = strict.count { it } / 60
            score += covHours + strictHours * 2
        }
        return score
    }

    fun isMoveFromSourceWeakening(source: AppGroup, target: AppGroup): Boolean {
        if (!source.enabled) return false
        return computeGroupStrictnessScore(target) < computeGroupStrictnessScore(source)
    }
}

object GroupTimerHelper {
    const val MAX_CUSTOM_DAYS = 90

    fun computeDurationMs(days: Int, hours: Int, minutes: Int = 0): Long {
        val safeDays = days.coerceAtLeast(0).toLong()
        val safeHours = hours.coerceAtLeast(0).toLong()
        val safeMinutes = minutes.coerceAtLeast(0).toLong()
        val totalMinutes = (safeDays * 1440L + safeHours * 60L + safeMinutes)
            .coerceAtMost(MAX_CUSTOM_DAYS * 1440L)
        return totalMinutes * 60_000L
    }

    fun formatRemainingDuration(remainingMs: Long): String {
        if (remainingMs <= 0L) return "0p"
        if (remainingMs < 60_000L) {
            return "${((remainingMs + 999L) / 1000L).coerceAtLeast(1L)}s"
        }
        val totalMinutes = (remainingMs + 59_999L) / 60_000L
        val days = totalMinutes / 1440L
        val hours = (totalMinutes % 1440L) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L && hours > 0L -> "${days}n ${hours}g"
            days > 0L -> "${days}n"
            hours > 0L && minutes > 0L -> "${hours}g ${minutes}p"
            hours > 0L -> "${hours}g"
            else -> "${minutes}p"
        }
    }

    fun isDetoxActiveNow(group: AppGroup, nowMs: Long = System.currentTimeMillis()): Boolean {
        return group.detoxUntilMs > nowMs
    }

    fun isPausedNow(group: AppGroup, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isDetoxActiveNow(group, nowMs)) return false
        return group.pausedUntilMs > nowMs
    }
}

object ScreenZenLogic {

    private const val MAX_PAUSE_SECONDS = 60

    val MINDFUL_PROMPTS = listOf(
        "Hít thở sâu một nhịp. Bạn có thật sự cần mở ứng dụng này lúc này?",
        "Mở vì có việc cụ thể hay chỉ vì thói quen lướt vô thức?",
        "Hãy đặt rõ số phút cần dùng — hết giờ hệ thống sẽ tự khóa lại ngay.",
        "Đóng ngay lúc này để cộng thêm 1 lần tự chủ cho chuỗi ngày kỷ luật.",
        "5 phút nữa nhìn lại, bạn có tiếc vì đã mở ứng dụng này không?",
        "Tâm trí đang cần nghỉ ngơi hay đang tìm cách né việc quan trọng?",
        "Hãy làm xong một việc nhỏ trước, phần thưởng sẽ ngon hơn nhiều.",
        "Cất điện thoại xuống 30 giây và nhìn ra xa để mắt được thư giãn."
    )

    fun computePauseSeconds(basePauseSeconds: Int, extraPerOpenSeconds: Int, opensToday: Int): Int {
        val safeBase = basePauseSeconds.coerceAtLeast(0)
        val safeExtra = extraPerOpenSeconds.coerceAtLeast(0)
        val safeOpens = opensToday.coerceAtLeast(0)
        return (safeBase + safeExtra * safeOpens).coerceAtMost(MAX_PAUSE_SECONDS)
    }

    fun clampSessionMinutes(raw: String, maxAllowed: Int): Int? {
        val parsed = raw.trim().toIntOrNull() ?: return null
        if (parsed < 1) return null
        return parsed.coerceAtMost(maxAllowed.coerceAtLeast(1))
    }

    fun clampSessionMinutes(value: Int, maxAllowed: Int): Int? {
        if (value < 1) return null
        return value.coerceAtMost(maxAllowed.coerceAtLeast(1))
    }

    fun evaluateUnlockEligibility(
        rules: ScreenZenRules,
        inStrictScheduleWindow: Boolean,
        dailyOpensUsed: Int,
        dailyMinutesUsed: Int,
        detoxRemainingMs: Long = 0L,
        cooldownRemainingMs: Long = 0L,
        windowAction: WindowAction? = null
    ): UnlockEligibility {
        if (detoxRemainingMs > 0L) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang Detox khóa cứng — còn ${GroupTimerHelper.formatRemainingDuration(detoxRemainingMs)} nữa mới mở lại."
            )
        }
        val strictBySchedule = inStrictScheduleWindow || windowAction == WindowAction.STRICT
        if (strictBySchedule) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang trong khung giờ khóa cứng — không thể mở ứng dụng này."
            )
        }
        // Nếu khung giờ chỉ định rõ là MINDFUL thì ghi đè tạm chế độ STRICT mặc định của nhóm
        val treatAsStrict = rules.mode == BlockMode.STRICT && windowAction != WindowAction.MINDFUL
        if (treatAsStrict) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang bật Chế độ chặn cứng — không cho phép mở tạm thời."
            )
        }
        if (cooldownRemainingMs > 0L) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang trong thời gian nghỉ giữa 2 lần mở — còn ${GroupTimerHelper.formatRemainingDuration(cooldownRemainingMs)} nữa mới được mở lại."
            )
        }

        if (rules.maxDailyOpensPerApp > 0 && dailyOpensUsed >= rules.maxDailyOpensPerApp) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đã dùng hết $dailyOpensUsed/${rules.maxDailyOpensPerApp} lần mở trong hôm nay."
            )
        }

        if (rules.maxDailyMinutesPerApp > 0) {
            val remaining = (rules.maxDailyMinutesPerApp - dailyMinutesUsed).coerceAtLeast(0)
            if (remaining <= 0) {
                return UnlockEligibility(
                    allowed = false,
                    maxGrantableMinutes = 0,
                    reason = "Đã dùng hết ngân sách ${rules.maxDailyMinutesPerApp} phút/ngày cho ứng dụng này."
                )
            }
            return UnlockEligibility(
                allowed = true,
                maxGrantableMinutes = minOf(rules.maxSessionMinutes.coerceAtLeast(1), remaining),
                reason = "Còn $remaining phút trong ngân sách hôm nay."
            )
        }

        return UnlockEligibility(
            allowed = true,
            maxGrantableMinutes = rules.maxSessionMinutes.coerceAtLeast(1),
            reason = "Tối đa ${rules.maxSessionMinutes} phút mỗi phiên mở."
        )
    }

    /**
     * Chỉ hiển thị thanh hạn mức (phút/lần mở mỗi ngày) khi quy tắc Nhắc nhở đang có hiệu lực.
     * Khi đang Detox, Chặn cứng hoặc trong khung giờ khóa cứng thì ẩn đi để không gây hiểu nhầm "vẫn còn 45p".
     */
    fun shouldShowDailyQuota(
        rules: ScreenZenRules,
        detoxRemainingMs: Long,
        windowAction: WindowAction?
    ): Boolean {
        if (detoxRemainingMs > 0L) return false
        if (windowAction == WindowAction.STRICT) return false
        if (rules.mode == BlockMode.STRICT && windowAction != WindowAction.MINDFUL) return false
        return true
    }

    fun computeCooldownRemainingMs(
        lastEndMs: Long,
        cooldownMinutes: Int,
        nowMs: Long
    ): Long {
        if (cooldownMinutes <= 0 || lastEndMs <= 0L) return 0L
        val cooldownMs = cooldownMinutes * 60_000L
        // Nếu đồng hồ thiết bị bị lùi lại sau khi phiên đã kết thúc (không còn phiên mở),
        // vẫn giữ tối đa 1 chu kỳ nghỉ để tránh lách cooldown bằng cách chỉnh giờ.
        if (lastEndMs > nowMs) return cooldownMs
        val readyAtMs = lastEndMs + cooldownMs
        return (readyAtMs - nowMs).coerceAtLeast(0L)
    }

    fun formatCountdown(remainingMs: Long): String {
        val totalSeconds = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

object BackupQuotaHelper {
    /**
     * Gộp hạn mức trong ngày theo giá trị lớn hơn (max) để việc nhập lại bản sao lưu cũ
     * cùng ngày không thể xóa lượt mở / số phút đã dùng.
     */
    fun mergeMaxCounts(existing: Map<String, Int>, incoming: Map<String, Int>): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        for ((k, v) in existing) {
            if (k.isNotBlank()) result[k] = v.coerceAtLeast(0)
        }
        for ((k, v) in incoming) {
            if (k.isBlank()) continue
            val prev = result[k] ?: 0
            result[k] = maxOf(prev, v.coerceAtLeast(0))
        }
        return result
    }
}

// --- Khóa ma sát nhiều bước theo TỪNG NHÓM (Đợi -> Nhập lý do -> Hỏi chắc chắn lần cuối) ---
enum class FrictionLevel(
    val key: String,
    val label: String,
    val waitSeconds: Int,
    val requireMath: Boolean,
    val requirePhrase: Boolean,
    val minReasonLength: Int,
    val finalConfirmWaitSeconds: Int
) {
    GENTLE("gentle", "Nhẹ (6s → Lý do → Hỏi lại)", 6, false, false, 8, 3),
    MEDIUM("medium", "Vừa (10s + Toán → Lý do → Hỏi lại)", 10, true, false, 10, 3),
    HARD("hard", "Khó (15s + Cam kết → Lý do → Hỏi lại)", 15, false, true, 12, 5),
    EXTREME("extreme", "Cực gắt (30s + Cả hai → Lý do → Hỏi lại)", 30, true, true, 15, 5);

    val severity: Int
        get() = when (this) {
            GENTLE -> 1
            MEDIUM -> 2
            HARD -> 3
            EXTREME -> 4
        }

    companion object {
        fun fromKey(raw: String?): FrictionLevel {
            return values().firstOrNull { it.key == raw } ?: MEDIUM
        }
    }
}

data class GroupFrictionConfig(
    val level: FrictionLevel,
    val waitSeconds: Int,
    val requireMath: Boolean,
    val requirePhrase: Boolean,
    val requireReason: Boolean,
    val minReasonLength: Int,
    val requireFinalConfirm: Boolean,
    val finalConfirmWaitSeconds: Int,
    val lockDuringStrictSchedule: Boolean
) {
    companion object {
        fun defaultFor(level: FrictionLevel, lockDuringStrict: Boolean = true): GroupFrictionConfig {
            return GroupFrictionConfig(
                level = level,
                waitSeconds = level.waitSeconds,
                requireMath = level.requireMath,
                requirePhrase = level.requirePhrase,
                requireReason = true,
                minReasonLength = level.minReasonLength,
                requireFinalConfirm = true,
                finalConfirmWaitSeconds = level.finalConfirmWaitSeconds,
                lockDuringStrictSchedule = lockDuringStrict
            )
        }
    }
}

data class FrictionChallenge(
    val level: FrictionLevel,
    val waitSeconds: Int,
    val mathPrompt: String?,
    val mathAnswer: Int?,
    val phrasePrompt: String?,
    val requireReason: Boolean,
    val minReasonLength: Int,
    val requireFinalConfirm: Boolean,
    val finalConfirmWaitSeconds: Int
)

object FrictionLogic {

    val DEFAULT_PHRASES = listOf(
        "toi chu dong chon tam dung",
        "toi chiu trach nhiem ve gio giac",
        "dung lai de tap trung tot hon",
        "het tam nghi toi se khoa lai",
        "toi khong mo theo thoi quen nua",
        "giu ky luat vi muc tieu cua minh",
        "chi mo khi that su can thiet",
        "bao ve thoi gian va su tap trung"
    )

    fun normalizePhrase(input: String): String {
        return input.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    }

    fun computeScore(cfg: GroupFrictionConfig): Int {
        var score = cfg.waitSeconds
        if (cfg.requireMath) score += 20
        if (cfg.requirePhrase) score += 30
        if (cfg.requireReason) score += 15 + cfg.minReasonLength
        if (cfg.requireFinalConfirm) score += 10 + cfg.finalConfirmWaitSeconds
        if (cfg.lockDuringStrictSchedule) score += 15
        return score
    }

    fun pickStrictestConfig(groups: List<AppGroup>): Pair<GroupFrictionConfig, String?> {
        val active = groups.filter { it.enabled }
        if (active.isEmpty()) {
            return Pair(GroupFrictionConfig.defaultFor(FrictionLevel.MEDIUM), null)
        }
        val best = active.maxByOrNull { computeScore(it.friction) } ?: active.first()
        return Pair(best.friction, best.name)
    }

    fun createChallenge(
        cfg: GroupFrictionConfig,
        seed: Long = System.currentTimeMillis(),
        customPhrases: List<String> = emptyList()
    ): FrictionChallenge {
        val s = kotlin.math.abs((seed % 100_000L).toInt())
        val a = 12 + (s % 14)
        val b = 4 + ((s ushr 3) % 7)
        val c = 7 + ((s ushr 6) % 19)
        val phrasePool = customPhrases.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { DEFAULT_PHRASES }
        return FrictionChallenge(
            level = cfg.level,
            waitSeconds = cfg.waitSeconds.coerceIn(0, 120),
            mathPrompt = if (cfg.requireMath) "$a × $b + $c = ?" else null,
            mathAnswer = if (cfg.requireMath) a * b + c else null,
            phrasePrompt = if (cfg.requirePhrase) phrasePool[s % phrasePool.size] else null,
            requireReason = cfg.requireReason,
            minReasonLength = cfg.minReasonLength.coerceIn(5, 80),
            requireFinalConfirm = cfg.requireFinalConfirm,
            finalConfirmWaitSeconds = cfg.finalConfirmWaitSeconds.coerceIn(0, 30)
        )
    }

    fun validateWaitAndChallenge(
        challenge: FrictionChallenge,
        waitRemainingSeconds: Int,
        mathInput: String,
        phraseInput: String
    ): String? {
        if (waitRemainingSeconds > 0) {
            return "Vui lòng chờ thêm $waitRemainingSeconds giây."
        }
        if (challenge.mathAnswer != null) {
            val parsed = mathInput.trim().toIntOrNull()
            if (parsed == null || parsed != challenge.mathAnswer) {
                return "Kết quả phép tính chưa chính xác."
            }
        }
        if (challenge.phrasePrompt != null) {
            if (normalizePhrase(phraseInput) != normalizePhrase(challenge.phrasePrompt)) {
                return "Hãy gõ đúng câu cam kết (không dấu)."
            }
        }
        return null
    }

    fun validateReason(rawReason: String, minLength: Int): String? {
        val cleaned = rawReason.trim().replace(Regex("\\s+"), " ")
        val safeMin = minLength.coerceIn(5, 80)
        if (cleaned.isEmpty()) {
            return "Hãy nhập lý do rõ ràng để tiếp tục."
        }
        if (cleaned.length < safeMin) {
            return "Lý do cần ít nhất $safeMin ký tự (hiện có ${cleaned.length}/$safeMin)."
        }
        val uniqueChars = cleaned.lowercase(Locale.ROOT).replace(" ", "").toSet().size
        if (uniqueChars < 3) {
            return "Đừng gõ lặp 1 ký tự nha — viết lý do thật lòng nhé."
        }
        return null
    }

    fun summarizeFriction(cfg: GroupFrictionConfig): String {
        val parts = mutableListOf("Đợi ${cfg.waitSeconds}s")
        if (cfg.requireMath) parts.add("Toán")
        if (cfg.requirePhrase) parts.add("Cam kết")
        if (cfg.requireReason) parts.add("Lý do")
        if (cfg.requireFinalConfirm) parts.add("Hỏi lại")
        return parts.joinToString(" → ")
    }

    fun isGroupLockedByStrictOrDetox(
        group: AppGroup,
        calendar: Calendar = Calendar.getInstance(),
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (GroupTimerHelper.isDetoxActiveNow(group, nowMs)) return true
        if (!group.enabled || GroupTimerHelper.isPausedNow(group, nowMs)) return false
        if (!group.friction.lockDuringStrictSchedule) return false
        // Chỉ từ chối chỉnh sửa khi đang trong KHUNG GIỜ khóa cứng có bật lịch và vẫn còn giờ không khóa trong tuần
        // (tránh lỗi quên bật khung giờ hoặc đặt khóa 24/7 dẫn đến tự nhốt vĩnh viễn không thể sửa lại).
        if (!group.schedule.enabled || !ScheduleHelper.hasAnyNonStrictMinute(group.schedule, group.rules.mode)) {
            return false
        }
        return ScheduleHelper.resolveActionAt(group, calendar) == WindowAction.STRICT
    }

    fun findActiveStrictGroup(
        groups: List<AppGroup>,
        calendar: Calendar = Calendar.getInstance(),
        nowMs: Long = System.currentTimeMillis(),
        scopedGroupId: String? = null
    ): AppGroup? {
        val candidates = if (scopedGroupId != null) {
            groups.filter { it.id == scopedGroupId }
        } else {
            groups
        }
        return candidates.firstOrNull { isGroupLockedByStrictOrDetox(it, calendar, nowMs) }
    }
}

object GroupCopyHelper {
    private val COPY_SUFFIX_REGEX = Regex("\\s*\\(bản sao(?:\\s+\\d+)?\\)$", RegexOption.IGNORE_CASE)

    fun buildCopyName(sourceName: String, existingNames: Collection<String>): String {
        val base = sourceName.trim().replace(COPY_SUFFIX_REGEX, "").trim().ifEmpty { "Nhóm" }
        val used = existingNames.map { it.trim().lowercase(Locale.ROOT) }.toSet()
        val firstCandidate = "$base (bản sao)"
        if (firstCandidate.lowercase(Locale.ROOT) !in used) {
            return firstCandidate
        }
        var n = 2
        while (true) {
            val candidate = "$base (bản sao $n)"
            if (candidate.lowercase(Locale.ROOT) !in used) {
                return candidate
            }
            n++
        }
    }

    fun duplicateGroup(
        source: AppGroup,
        existingGroups: List<AppGroup>,
        nowMs: Long = System.currentTimeMillis()
    ): AppGroup {
        val usedIds = existingGroups.map { it.id }.toSet()
        var newId = "group_$nowMs"
        var idSuffix = 2
        while (newId in usedIds) {
            newId = "group_${nowMs}_$idSuffix"
            idSuffix++
        }

        val copiedWindows = ScheduleHelper.effectiveWindows(source.schedule).mapIndexed { index, win ->
            win.copy(
                id = "win_${nowMs}_$index",
                activeDays = win.activeDays.toSet()
            )
        }
        val primaryWin = copiedWindows.first()

        return AppGroup(
            id = newId,
            name = buildCopyName(source.name, existingGroups.map { it.name }),
            colorKey = source.colorKey,
            enabled = source.enabled,
            packages = source.packages.toSet(),
            rules = source.rules.copy(),
            schedule = source.schedule.copy(
                activeDays = primaryWin.activeDays.toSet(),
                windows = copiedWindows
            ),
            friction = source.friction.copy(),
            pausedUntilMs = 0L,
            detoxUntilMs = 0L,
            blockedWebRules = source.blockedWebRules.toSet(),
            contentRules = source.contentRules.copy(),
            emergencyBreak = source.emergencyBreak.copy()
        )
    }

    fun insertAfterSource(
        groups: List<AppGroup>,
        sourceGroupId: String,
        copy: AppGroup
    ): List<AppGroup> {
        val idx = groups.indexOfFirst { it.id == sourceGroupId }
        val result = groups.toMutableList()
        if (idx >= 0) {
            result.add(idx + 1, copy)
        } else {
            result.add(copy)
        }
        return result
    }

    fun hasUnsavedChanges(original: AppGroup, draft: AppGroup): Boolean {
        if (original.name != draft.name) return true
        if (original.colorKey != draft.colorKey) return true
        if (original.enabled != draft.enabled) return true
        if (original.packages != draft.packages) return true
        if (original.blockedWebRules != draft.blockedWebRules) return true
        if (original.contentRules != draft.contentRules) return true
        if (original.rules != draft.rules) return true
        if (original.friction != draft.friction) return true
        if (original.emergencyBreak != draft.emergencyBreak) return true
        if (original.schedule.enabled != draft.schedule.enabled) return true
        if (original.schedule.outsideAction != draft.schedule.outsideAction) return true
        val origWins = ScheduleHelper.effectiveWindows(original.schedule)
        val draftWins = ScheduleHelper.effectiveWindows(draft.schedule)
        if (origWins.size != draftWins.size) return true
        return origWins.zip(draftWins).any { (a, b) ->
            a.startHour != b.startHour ||
                a.startMinute != b.startMinute ||
                a.endHour != b.endHour ||
                a.endMinute != b.endMinute ||
                a.activeDays != b.activeDays ||
                a.action != b.action ||
                a.enabled != b.enabled ||
                a.label != b.label
        }
    }
}

