package com.coloros.shield

import org.json.JSONObject

data class EmergencyBreakConfig(
    val enabled: Boolean = true,
    val maxDailyMinutes: Int = DEFAULT_MAX_DAILY_MINUTES,
    val maxPerBreakMinutes: Int = DEFAULT_MAX_PER_BREAK_MINUTES,
    val maxBreaksPerDay: Int = DEFAULT_MAX_BREAKS_PER_DAY,
    val cooldownMinutes: Int = DEFAULT_COOLDOWN_MINUTES,
    val requireFriction: Boolean = false,
    val allowDuringStrict: Boolean = true,
    val allowDuringDetox: Boolean = false
) {
    fun normalized(): EmergencyBreakConfig {
        return copy(
            maxDailyMinutes = maxDailyMinutes.coerceIn(0, MAX_DAILY_MINUTES_LIMIT),
            maxPerBreakMinutes = maxPerBreakMinutes.coerceIn(1, MAX_PER_BREAK_MINUTES_LIMIT),
            maxBreaksPerDay = maxBreaksPerDay.coerceIn(0, MAX_BREAKS_PER_DAY_LIMIT),
            cooldownMinutes = cooldownMinutes.coerceIn(0, MAX_COOLDOWN_MINUTES_LIMIT)
        )
    }

    fun toJsonString(): String {
        val safe = normalized()
        return JSONObject().apply {
            put("enabled", safe.enabled)
            put("maxDailyMinutes", safe.maxDailyMinutes)
            put("maxPerBreakMinutes", safe.maxPerBreakMinutes)
            put("maxBreaksPerDay", safe.maxBreaksPerDay)
            put("cooldownMinutes", safe.cooldownMinutes)
            put("requireFriction", safe.requireFriction)
            put("allowDuringStrict", safe.allowDuringStrict)
            put("allowDuringDetox", safe.allowDuringDetox)
        }.toString()
    }

    companion object {
        const val DEFAULT_MAX_DAILY_MINUTES = 5
        const val DEFAULT_MAX_PER_BREAK_MINUTES = 5
        const val DEFAULT_MAX_BREAKS_PER_DAY = 0
        const val DEFAULT_COOLDOWN_MINUTES = 5

        const val MAX_DAILY_MINUTES_LIMIT = 720
        const val MAX_PER_BREAK_MINUTES_LIMIT = 120
        const val MAX_BREAKS_PER_DAY_LIMIT = 50
        const val MAX_COOLDOWN_MINUTES_LIMIT = 240

        fun fromJsonString(raw: String?): EmergencyBreakConfig {
            if (raw.isNullOrBlank()) return EmergencyBreakConfig()
            return try {
                val obj = JSONObject(raw)
                EmergencyBreakConfig(
                    enabled = obj.optBoolean("enabled", true),
                    maxDailyMinutes = obj.optInt("maxDailyMinutes", DEFAULT_MAX_DAILY_MINUTES),
                    maxPerBreakMinutes = obj.optInt("maxPerBreakMinutes", DEFAULT_MAX_PER_BREAK_MINUTES),
                    maxBreaksPerDay = obj.optInt("maxBreaksPerDay", DEFAULT_MAX_BREAKS_PER_DAY),
                    cooldownMinutes = obj.optInt("cooldownMinutes", DEFAULT_COOLDOWN_MINUTES),
                    requireFriction = obj.optBoolean("requireFriction", false),
                    allowDuringStrict = obj.optBoolean("allowDuringStrict", true),
                    allowDuringDetox = obj.optBoolean("allowDuringDetox", false)
                ).normalized()
            } catch (_: Exception) {
                EmergencyBreakConfig()
            }
        }
    }
}

data class EmergencyBreakEligibility(
    val allowed: Boolean,
    val isActiveNow: Boolean,
    val activeRemainingMs: Long,
    val cooldownRemainingMs: Long,
    val remainingDailyMinutes: Int?, // null = unlimited
    val remainingBreaksToday: Int?,  // null = unlimited
    val maxGrantableMinutes: Int,
    val reason: String = "",
    val partialScopeNote: String = ""
)

object EmergencyBreakLogic {

    fun isActiveNow(activeUntilMs: Long, nowMs: Long): Boolean {
        return activeUntilMs > nowMs
    }

    fun effectiveLastEndedMs(storedLastEndedMs: Long, activeUntilMs: Long, nowMs: Long): Long {
        return if (activeUntilMs in 1L..nowMs) {
            maxOf(storedLastEndedMs, activeUntilMs)
        } else {
            storedLastEndedMs
        }
    }

    /**
     * Bảo vệ cả trường hợp người dùng lùi đồng hồ hệ thống để né thời gian chờ liên tiếp.
     */
    fun computeCooldownRemainingMs(lastEndedMs: Long, cooldownMinutes: Int, nowMs: Long): Long {
        if (cooldownMinutes <= 0 || lastEndedMs <= 0L) return 0L
        val cooldownMs = cooldownMinutes * 60_000L
        if (nowMs < lastEndedMs) return cooldownMs
        val elapsed = nowMs - lastEndedMs
        return (cooldownMs - elapsed).coerceAtLeast(0L)
    }

    fun evaluateEligibility(
        config: EmergencyBreakConfig,
        activeUntilMs: Long,
        usedCountToday: Int,
        usedMinutesToday: Int,
        storedLastEndedMs: Long,
        nowMs: Long,
        hasActiveDetoxGroup: Boolean = false,
        hasActiveStrictGroup: Boolean = false,
        hasActivePausableGroup: Boolean = true
    ): EmergencyBreakEligibility {
        val safeCfg = config.normalized()
        val safeUsedCount = usedCountToday.coerceAtLeast(0)
        val safeUsedMinutes = usedMinutesToday.coerceAtLeast(0)
        val activeNow = isActiveNow(activeUntilMs, nowMs)
        val activeRemainingMs = if (activeNow) (activeUntilMs - nowMs).coerceAtLeast(0L) else 0L
        val lastEnded = effectiveLastEndedMs(storedLastEndedMs, activeUntilMs, nowMs)
        val cooldownRemainingMs = if (activeNow) 0L else computeCooldownRemainingMs(lastEnded, safeCfg.cooldownMinutes, nowMs)

        val remDailyMinutes = if (safeCfg.maxDailyMinutes > 0) {
            (safeCfg.maxDailyMinutes - safeUsedMinutes).coerceAtLeast(0)
        } else {
            null
        }
        val remBreaks = if (safeCfg.maxBreaksPerDay > 0) {
            (safeCfg.maxBreaksPerDay - safeUsedCount).coerceAtLeast(0)
        } else {
            null
        }

        if (!safeCfg.enabled) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = activeNow,
                activeRemainingMs = activeRemainingMs,
                cooldownRemainingMs = cooldownRemainingMs,
                remainingDailyMinutes = remDailyMinutes,
                remainingBreaksToday = remBreaks,
                maxGrantableMinutes = 0,
                reason = "Tính năng Nghỉ khẩn cấp đang tắt."
            )
        }

        if (activeNow) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = true,
                activeRemainingMs = activeRemainingMs,
                cooldownRemainingMs = 0L,
                remainingDailyMinutes = remDailyMinutes,
                remainingBreaksToday = remBreaks,
                maxGrantableMinutes = 0,
                reason = "Đang trong lượt nghỉ khẩn cấp (còn ${ScreenZenLogic.formatCountdown(activeRemainingMs)})."
            )
        }

        if (cooldownRemainingMs > 0L) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = false,
                activeRemainingMs = 0L,
                cooldownRemainingMs = cooldownRemainingMs,
                remainingDailyMinutes = remDailyMinutes,
                remainingBreaksToday = remBreaks,
                maxGrantableMinutes = 0,
                reason = "Chờ thêm ${ScreenZenLogic.formatCountdown(cooldownRemainingMs)} để tránh nghỉ liên tiếp."
            )
        }

        if (remBreaks != null && remBreaks <= 0) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = false,
                activeRemainingMs = 0L,
                cooldownRemainingMs = 0L,
                remainingDailyMinutes = remDailyMinutes,
                remainingBreaksToday = 0,
                maxGrantableMinutes = 0,
                reason = "Đã dùng hết $safeUsedCount/${safeCfg.maxBreaksPerDay} lần nghỉ khẩn cấp hôm nay."
            )
        }

        if (remDailyMinutes != null && remDailyMinutes <= 0) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = false,
                activeRemainingMs = 0L,
                cooldownRemainingMs = 0L,
                remainingDailyMinutes = 0,
                remainingBreaksToday = remBreaks,
                maxGrantableMinutes = 0,
                reason = "Đã dùng hết $safeUsedMinutes/${safeCfg.maxDailyMinutes} phút nghỉ khẩn cấp hôm nay."
            )
        }

        val blockedByDetox = hasActiveDetoxGroup && !safeCfg.allowDuringDetox
        val blockedByStrict = hasActiveStrictGroup && !safeCfg.allowDuringStrict
        val canPauseSomething = hasActivePausableGroup ||
            (hasActiveDetoxGroup && safeCfg.allowDuringDetox) ||
            (hasActiveStrictGroup && safeCfg.allowDuringStrict)

        if (!canPauseSomething && blockedByDetox) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = false,
                activeRemainingMs = 0L,
                cooldownRemainingMs = 0L,
                remainingDailyMinutes = remDailyMinutes,
                remainingBreaksToday = remBreaks,
                maxGrantableMinutes = 0,
                reason = "Đang Detox khóa cứng — tùy chọn vượt Detox đang tắt."
            )
        }

        if (!canPauseSomething && blockedByStrict) {
            return EmergencyBreakEligibility(
                allowed = false,
                isActiveNow = false,
                activeRemainingMs = 0L,
                cooldownRemainingMs = 0L,
                remainingDailyMinutes = remDailyMinutes,
                remainingBreaksToday = remBreaks,
                maxGrantableMinutes = 0,
                reason = "Đang trong khung khóa cứng — tùy chọn vượt khóa cứng đang tắt."
            )
        }

        val maxGrantable = if (remDailyMinutes != null) {
            minOf(safeCfg.maxPerBreakMinutes, remDailyMinutes)
        } else {
            safeCfg.maxPerBreakMinutes
        }.coerceAtLeast(1)

        val partialNote = when {
            blockedByDetox && blockedByStrict ->
                "Lưu ý: Các nhóm đang Detox hoặc khóa cứng theo lịch vẫn sẽ giữ khóa."
            blockedByDetox ->
                "Lưu ý: Các nhóm đang Detox vẫn sẽ giữ khóa."
            blockedByStrict ->
                "Lưu ý: Các nhóm đang khóa cứng theo lịch vẫn sẽ giữ khóa."
            else -> ""
        }

        return EmergencyBreakEligibility(
            allowed = true,
            isActiveNow = false,
            activeRemainingMs = 0L,
            cooldownRemainingMs = 0L,
            remainingDailyMinutes = remDailyMinutes,
            remainingBreaksToday = remBreaks,
            maxGrantableMinutes = maxGrantable,
            partialScopeNote = partialNote
        )
    }

    fun clampBreakMinutes(requestedMinutes: Int, maxGrantableMinutes: Int): Int? {
        if (requestedMinutes <= 0 || maxGrantableMinutes <= 0) return null
        return requestedMinutes.coerceIn(1, maxGrantableMinutes)
    }

    /**
     * Khi người dùng kết thúc nghỉ sớm, hoàn lại đúng số phút nguyên chưa sử dụng.
     */
    fun computeEarlyEndRefundMinutes(
        startedAtMs: Long,
        grantedMinutes: Int,
        nowMs: Long
    ): Int {
        if (startedAtMs <= 0L || grantedMinutes <= 0 || nowMs <= startedAtMs) return 0
        val elapsedMs = (nowMs - startedAtMs).coerceAtLeast(0L)
        val usedWholeMinutes = ((elapsedMs + 59_999L) / 60_000L).toInt().coerceIn(1, grantedMinutes)
        return (grantedMinutes - usedWholeMinutes).coerceAtLeast(0)
    }

    fun isGroupExemptDuringBreak(
        config: EmergencyBreakConfig,
        isDetoxActive: Boolean,
        isStrictScheduleActive: Boolean
    ): Boolean {
        if (!config.enabled) return false
        if (isDetoxActive) return config.allowDuringDetox
        if (isStrictScheduleActive) return config.allowDuringStrict
        return true
    }

    fun detectWeakeningReasons(old: EmergencyBreakConfig, new: EmergencyBreakConfig): List<String> {
        val o = old.normalized()
        val n = new.normalized()
        val reasons = mutableListOf<String>()
        if (!o.enabled && n.enabled) {
            reasons.add("Bật lại Nghỉ khẩn cấp")
        }
        if (o.maxDailyMinutes > 0 && n.maxDailyMinutes == 0) {
            reasons.add("Bỏ giới hạn phút/ngày")
        } else if (o.maxDailyMinutes > 0 && n.maxDailyMinutes > o.maxDailyMinutes) {
            reasons.add("Tăng phút/ngày (${o.maxDailyMinutes} → ${n.maxDailyMinutes}p)")
        }
        if (n.maxPerBreakMinutes > o.maxPerBreakMinutes) {
            reasons.add("Tăng tối đa mỗi lần (${o.maxPerBreakMinutes} → ${n.maxPerBreakMinutes}p)")
        }
        if (o.maxBreaksPerDay > 0 && n.maxBreaksPerDay == 0) {
            reasons.add("Bỏ giới hạn số lần/ngày")
        } else if (o.maxBreaksPerDay > 0 && n.maxBreaksPerDay > o.maxBreaksPerDay) {
            reasons.add("Tăng số lần/ngày (${o.maxBreaksPerDay} → ${n.maxBreaksPerDay} lần)")
        }
        if (n.cooldownMinutes < o.cooldownMinutes) {
            reasons.add("Giảm chờ giữa 2 lần (${o.cooldownMinutes} → ${n.cooldownMinutes}p)")
        }
        if (o.requireFriction && !n.requireFriction) {
            reasons.add("Tắt yêu cầu Khóa ma sát trước khi nghỉ")
        }
        if (!o.allowDuringStrict && n.allowDuringStrict) {
            reasons.add("Cho phép nghỉ khi đang khóa cứng theo lịch")
        }
        if (!o.allowDuringDetox && n.allowDuringDetox) {
            reasons.add("Cho phép nghỉ khi đang Detox")
        }
        return reasons
    }

    fun suggestQuickDurations(maxGrantableMinutes: Int): List<Int> {
        if (maxGrantableMinutes <= 0) return emptyList()
        val base = listOf(1, 2, 3, 5, 10, 15, 20, 30)
        val filtered = base.filter { it <= maxGrantableMinutes }.toMutableList()
        if (maxGrantableMinutes !in filtered) {
            filtered.add(maxGrantableMinutes)
        }
        return filtered.distinct().sorted().take(5)
    }

    fun summarizeConfig(config: EmergencyBreakConfig): String {
        val safe = config.normalized()
        if (!safe.enabled) return "Đang tắt tính năng Nghỉ khẩn cấp."
        val dailyText = if (safe.maxDailyMinutes > 0) "${safe.maxDailyMinutes}p/ngày" else "không giới hạn/ngày"
        val perText = "tối đa ${safe.maxPerBreakMinutes}p/lần"
        val countText = if (safe.maxBreaksPerDay > 0) " · ${safe.maxBreaksPerDay} lần/ngày" else ""
        val cooldownText = if (safe.cooldownMinutes > 0) " · nghỉ ${safe.cooldownMinutes}p giữa 2 lần" else " · không chờ giữa 2 lần"
        return "$dailyText · $perText$countText$cooldownText"
    }
}
