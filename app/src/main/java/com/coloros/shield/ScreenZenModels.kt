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
    val schedule: ScheduleConfig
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
    val type: String, // "BLOCK" | "UNLOCK" | "TURN_BACK"
    val packageName: String,
    val label: String,
    val minutes: Int,
    val timestampMs: Long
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
        dailyMinutesUsed: Int
    ): UnlockEligibility {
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
