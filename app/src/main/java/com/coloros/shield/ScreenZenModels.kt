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

data class ScreenZenRules(
    val mode: BlockMode,
    val basePauseSeconds: Int,
    val extraPausePerOpenSeconds: Int,
    val maxSessionMinutes: Int,
    val maxDailyOpensPerApp: Int,
    val maxDailyMinutesPerApp: Int
)

data class ScheduleConfig(
    val enabled: Boolean,
    val strictDuringSchedule: Boolean,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val activeDays: Set<Int>
)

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
    val detoxUntilMs: Long = 0L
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
    val groupName: String = ""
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

object ScheduleHelper {

    fun isWithinSchedule(config: ScheduleConfig, calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!config.enabled) return true
        if (config.activeDays.isEmpty()) return false

        val nowMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val startMinutes = config.startHour * 60 + config.startMinute
        val endMinutes = config.endHour * 60 + config.endMinute
        val today = calendar.get(Calendar.DAY_OF_WEEK)

        if (startMinutes == endMinutes) {
            return config.activeDays.contains(today)
        }

        return if (startMinutes < endMinutes) {
            config.activeDays.contains(today) && nowMinutes in startMinutes until endMinutes
        } else {
            val yesterday = if (today == Calendar.SUNDAY) Calendar.SATURDAY else today - 1
            (nowMinutes >= startMinutes && config.activeDays.contains(today)) ||
                (nowMinutes < endMinutes && config.activeDays.contains(yesterday))
        }
    }

    fun formatTime(hour: Int, minute: Int): String {
        return String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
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
        "Đóng ngay lúc này để cộng thêm 1 lần tự chủ cho chuỗi ngày kỷ luật."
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
        detoxRemainingMs: Long = 0L
    ): UnlockEligibility {
        if (detoxRemainingMs > 0L) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang Detox khóa cứng — còn ${GroupTimerHelper.formatRemainingDuration(detoxRemainingMs)} nữa mới mở lại."
            )
        }
        if (rules.mode == BlockMode.STRICT) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang bật Chế độ chặn cứng — không cho phép mở tạm thời."
            )
        }

        if (inStrictScheduleWindow) {
            return UnlockEligibility(
                allowed = false,
                maxGrantableMinutes = 0,
                reason = "Đang trong khung giờ khóa cứng — không thể mở ứng dụng này."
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

    fun formatCountdown(remainingMs: Long): String {
        val totalSeconds = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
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

    private val PHRASES = listOf(
        "toi chu dong chon tam dung",
        "toi chiu trach nhiem ve gio giac",
        "dung lai de tap trung tot hon",
        "het tam nghi toi se khoa lai"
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

    fun createChallenge(cfg: GroupFrictionConfig, seed: Long = System.currentTimeMillis()): FrictionChallenge {
        val s = kotlin.math.abs((seed % 100_000L).toInt())
        val a = 12 + (s % 14)
        val b = 4 + ((s ushr 3) % 7)
        val c = 7 + ((s ushr 6) % 19)
        return FrictionChallenge(
            level = cfg.level,
            waitSeconds = cfg.waitSeconds.coerceIn(0, 120),
            mathPrompt = if (cfg.requireMath) "$a × $b + $c = ?" else null,
            mathAnswer = if (cfg.requireMath) a * b + c else null,
            phrasePrompt = if (cfg.requirePhrase) PHRASES[s % PHRASES.size] else null,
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

    fun findActiveStrictGroup(
        groups: List<AppGroup>,
        calendar: Calendar = Calendar.getInstance(),
        nowMs: Long = System.currentTimeMillis()
    ): AppGroup? {
        return groups.firstOrNull { g ->
            GroupTimerHelper.isDetoxActiveNow(g, nowMs) || (
                g.enabled &&
                    !GroupTimerHelper.isPausedNow(g, nowMs) &&
                    g.friction.lockDuringStrictSchedule &&
                    ScheduleHelper.isWithinSchedule(g.schedule, calendar) &&
                    (g.rules.mode == BlockMode.STRICT || (g.schedule.enabled && g.schedule.strictDuringSchedule))
                )
        }
    }
}
