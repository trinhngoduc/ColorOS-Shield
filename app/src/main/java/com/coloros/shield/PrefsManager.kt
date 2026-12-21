package com.coloros.shield

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PrefsManager private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isBlockingEnabled(): Boolean = prefs.getBoolean(KEY_BLOCKING_ENABLED, true)

    fun setBlockingEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_BLOCKING_ENABLED, enabled)
        if (enabled) editor.putLong(KEY_PAUSED_UNTIL_MS, 0L)
        editor.apply()
    }

    fun getPausedUntilMs(): Long = prefs.getLong(KEY_PAUSED_UNTIL_MS, 0L)

    fun isPaused(nowMs: Long = System.currentTimeMillis()): Boolean = getPausedUntilMs() > nowMs

    fun pauseForMinutes(minutes: Int) {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, System.currentTimeMillis() + minutes * 60_000L).apply()
    }

    fun resumeNow() {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, 0L).apply()
    }

    fun getScreenZenRules(): ScreenZenRules {
        return ScreenZenRules(
            mode = BlockMode.fromKey(prefs.getString(KEY_BLOCK_MODE, BlockMode.MINDFUL.key)),
            basePauseSeconds = prefs.getInt(KEY_BASE_PAUSE_SEC, 5),
            extraPausePerOpenSeconds = prefs.getInt(KEY_EXTRA_PAUSE_SEC, 3),
            maxSessionMinutes = prefs.getInt(KEY_MAX_SESSION_MIN, 30),
            maxDailyOpensPerApp = prefs.getInt(KEY_MAX_DAILY_OPENS, 5),
            maxDailyMinutesPerApp = prefs.getInt(KEY_MAX_DAILY_MINUTES, 30)
        )
    }

    fun saveScreenZenRules(rules: ScreenZenRules) {
        prefs.edit()
            .putString(KEY_BLOCK_MODE, rules.mode.key)
            .putInt(KEY_BASE_PAUSE_SEC, rules.basePauseSeconds.coerceIn(0, 60))
            .putInt(KEY_EXTRA_PAUSE_SEC, rules.extraPausePerOpenSeconds.coerceIn(0, 15))
            .putInt(KEY_MAX_SESSION_MIN, rules.maxSessionMinutes.coerceIn(1, 120))
            .putInt(KEY_MAX_DAILY_OPENS, rules.maxDailyOpensPerApp.coerceIn(0, 99))
            .putInt(KEY_MAX_DAILY_MINUTES, rules.maxDailyMinutesPerApp.coerceIn(0, 480))
            .apply()
    }

    fun getScheduleConfig(): ScheduleConfig {
        val storedDays = prefs.getStringSet(KEY_SCHEDULE_DAYS, null)
        val activeDays = if (storedDays.isNullOrEmpty()) {
            DEFAULT_ACTIVE_DAYS
        } else {
            storedDays.mapNotNull { it.toIntOrNull() }.toSet().ifEmpty { DEFAULT_ACTIVE_DAYS }
        }
        return ScheduleConfig(
            enabled = prefs.getBoolean(KEY_SCHEDULE_ENABLED, false),
            strictDuringSchedule = prefs.getBoolean(KEY_SCHEDULE_STRICT, true),
            startHour = prefs.getInt(KEY_SCHEDULE_START_HOUR, 8),
            startMinute = prefs.getInt(KEY_SCHEDULE_START_MINUTE, 0),
            endHour = prefs.getInt(KEY_SCHEDULE_END_HOUR, 22),
            endMinute = prefs.getInt(KEY_SCHEDULE_END_MINUTE, 0),
            activeDays = activeDays
        )
    }

    fun saveScheduleConfig(config: ScheduleConfig) {
        val dayStrings = config.activeDays.map { it.toString() }.toSet()
        prefs.edit()
            .putBoolean(KEY_SCHEDULE_ENABLED, config.enabled)
            .putBoolean(KEY_SCHEDULE_STRICT, config.strictDuringSchedule)
            .putInt(KEY_SCHEDULE_START_HOUR, config.startHour)
            .putInt(KEY_SCHEDULE_START_MINUTE, config.startMinute)
            .putInt(KEY_SCHEDULE_END_HOUR, config.endHour)
            .putInt(KEY_SCHEDULE_END_MINUTE, config.endMinute)
            .putStringSet(KEY_SCHEDULE_DAYS, HashSet(dayStrings))
            .apply()
    }

    fun isBlockingActiveNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isBlockingEnabled()) return false
        if (isPaused(nowMs)) return false
        // Khi đã có cấu hình theo nhóm (v5+), lịch giờ được kiểm soát độc lập bên trong từng nhóm,
        // tránh bị lịch giờ cũ (legacy) âm thầm tắt toàn bộ bảo vệ.
        if (getAppGroups().isNotEmpty()) return true
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        return ScheduleHelper.isWithinSchedule(getScheduleConfig(), calendar)
    }

    fun getBlockedPackages(): Set<String> {
        val stored = prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet())
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun isPackageBlocked(packageName: String): Boolean = getBlockedPackages().contains(packageName)

    fun setPackageBlocked(packageName: String, blocked: Boolean) {
        val updated = HashSet(getBlockedPackages())
        if (blocked) updated.add(packageName) else updated.remove(packageName)
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, updated).apply()
    }

    fun clearAllBlockedPackages() {
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, emptySet()).apply()
    }

    // --- Nhóm ứng dụng độc lập (AppGroup) ---
    fun getAppGroups(): List<AppGroup> {
        val raw = prefs.getString(KEY_APP_GROUPS_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkgs = mutableSetOf<String>()
                    val pkgArr = obj.optJSONArray("packages")
                    if (pkgArr != null) {
                        for (j in 0 until pkgArr.length()) {
                            val p = pkgArr.optString(j)
                            if (p.isNotBlank()) pkgs.add(p)
                        }
                    }
                    val rulesObj = obj.optJSONObject("rules")
                    val rules = if (rulesObj != null) {
                        ScreenZenRules(
                            mode = BlockMode.fromKey(rulesObj.optString("mode")),
                            basePauseSeconds = rulesObj.optInt("basePause", 5),
                            extraPausePerOpenSeconds = rulesObj.optInt("extraPause", 3),
                            maxSessionMinutes = rulesObj.optInt("maxSessionMin", 15),
                            maxDailyOpensPerApp = rulesObj.optInt("maxDailyOpens", 5),
                            maxDailyMinutesPerApp = rulesObj.optInt("maxDailyMinutes", 30)
                        )
                    } else {
                        getScreenZenRules()
                    }
                    val schedObj = obj.optJSONObject("schedule")
                    val schedule = if (schedObj != null) {
                        val legacyDays = mutableSetOf<Int>()
                        val dayArr = schedObj.optJSONArray("days")
                        if (dayArr != null) {
                            for (k in 0 until dayArr.length()) legacyDays.add(dayArr.optInt(k))
                        }
                        val safeLegacyDays = legacyDays.ifEmpty { DEFAULT_ACTIVE_DAYS }
                        val legacyStrict = schedObj.optBoolean("strict", false)
                        val legacyStartH = schedObj.optInt("startHour", 8)
                        val legacyStartM = schedObj.optInt("startMinute", 0)
                        val legacyEndH = schedObj.optInt("endHour", 22)
                        val legacyEndM = schedObj.optInt("endMinute", 0)

                        val parsedWindows = mutableListOf<ScheduleWindow>()
                        val windowsArr = schedObj.optJSONArray("windows")
                        if (windowsArr != null) {
                            for (w in 0 until windowsArr.length()) {
                                val wObj = windowsArr.optJSONObject(w) ?: continue
                                val wDays = mutableSetOf<Int>()
                                val wDayArr = wObj.optJSONArray("days")
                                if (wDayArr != null) {
                                    for (d in 0 until wDayArr.length()) wDays.add(wDayArr.optInt(d))
                                }
                                parsedWindows.add(
                                    ScheduleWindow(
                                        id = wObj.optString("id", "win_${i}_$w"),
                                        startHour = wObj.optInt("startHour", 8).coerceIn(0, 23),
                                        startMinute = wObj.optInt("startMinute", 0).coerceIn(0, 59),
                                        endHour = wObj.optInt("endHour", 22).coerceIn(0, 23),
                                        endMinute = wObj.optInt("endMinute", 0).coerceIn(0, 59),
                                        activeDays = wDays.ifEmpty { DEFAULT_ACTIVE_DAYS },
                                        strictDuringWindow = wObj.optBoolean("strict", false)
                                    )
                                )
                            }
                        }
                        val finalWindows = if (parsedWindows.isNotEmpty()) {
                            parsedWindows
                        } else {
                            listOf(
                                ScheduleWindow(
                                    id = "win_${i}_0",
                                    startHour = legacyStartH.coerceIn(0, 23),
                                    startMinute = legacyStartM.coerceIn(0, 59),
                                    endHour = legacyEndH.coerceIn(0, 23),
                                    endMinute = legacyEndM.coerceIn(0, 59),
                                    activeDays = safeLegacyDays,
                                    strictDuringWindow = legacyStrict
                                )
                            )
                        }
                        val primary = finalWindows.first()
                        ScheduleConfig(
                            enabled = schedObj.optBoolean("enabled", false),
                            strictDuringSchedule = finalWindows.any { it.strictDuringWindow },
                            startHour = primary.startHour,
                            startMinute = primary.startMinute,
                            endHour = primary.endHour,
                            endMinute = primary.endMinute,
                            activeDays = primary.activeDays,
                            windows = finalWindows
                        )
                    } else {
                        getScheduleConfig()
                    }
                    val fricObj = obj.optJSONObject("friction")
                    val friction = if (fricObj != null) {
                        val lvl = FrictionLevel.fromKey(fricObj.optString("level", FrictionLevel.MEDIUM.key))
                        GroupFrictionConfig(
                            level = lvl,
                            waitSeconds = fricObj.optInt("waitSec", lvl.waitSeconds).coerceIn(0, 120),
                            requireMath = fricObj.optBoolean("math", lvl.requireMath),
                            requirePhrase = fricObj.optBoolean("phrase", lvl.requirePhrase),
                            requireReason = fricObj.optBoolean("reason", true),
                            minReasonLength = fricObj.optInt("minReasonLen", lvl.minReasonLength).coerceIn(5, 80),
                            requireFinalConfirm = fricObj.optBoolean("confirm", true),
                            finalConfirmWaitSeconds = fricObj.optInt("confirmWaitSec", lvl.finalConfirmWaitSeconds).coerceIn(0, 30),
                            lockDuringStrictSchedule = fricObj.optBoolean("lockStrict", true)
                        )
                    } else {
                        GroupFrictionConfig.defaultFor(FrictionLevel.MEDIUM)
                    }
                    add(
                        AppGroup(
                            id = obj.optString("id", "group_$i"),
                            name = obj.optString("name", "Nhóm $i"),
                            colorKey = obj.optString("colorKey", "teal"),
                            enabled = obj.optBoolean("enabled", true),
                            packages = pkgs,
                            rules = rules,
                            schedule = schedule,
                            friction = friction,
                            pausedUntilMs = obj.optLong("pausedUntilMs", 0L),
                            detoxUntilMs = obj.optLong("detoxUntilMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAppGroups(groups: List<AppGroup>) {
        val array = JSONArray()
        for (g in groups) {
            val pkgs = JSONArray().apply { g.packages.forEach { put(it) } }
            val rulesObj = JSONObject().apply {
                put("mode", g.rules.mode.key)
                put("basePause", g.rules.basePauseSeconds)
                put("extraPause", g.rules.extraPausePerOpenSeconds)
                put("maxSessionMin", g.rules.maxSessionMinutes)
                put("maxDailyOpens", g.rules.maxDailyOpensPerApp)
                put("maxDailyMinutes", g.rules.maxDailyMinutesPerApp)
            }
            val windowsList = ScheduleHelper.effectiveWindows(g.schedule)
            val primaryWin = windowsList.first()
            val daysArr = JSONArray().apply { primaryWin.activeDays.forEach { put(it) } }
            val windowsArr = JSONArray().apply {
                for (win in windowsList) {
                    put(
                        JSONObject().apply {
                            put("id", win.id)
                            put("startHour", win.startHour)
                            put("startMinute", win.startMinute)
                            put("endHour", win.endHour)
                            put("endMinute", win.endMinute)
                            put("strict", win.strictDuringWindow)
                            put("days", JSONArray().apply { win.activeDays.forEach { put(it) } })
                        }
                    )
                }
            }
            val schedObj = JSONObject().apply {
                put("enabled", g.schedule.enabled)
                put("strict", windowsList.any { it.strictDuringWindow })
                put("startHour", primaryWin.startHour)
                put("startMinute", primaryWin.startMinute)
                put("endHour", primaryWin.endHour)
                put("endMinute", primaryWin.endMinute)
                put("days", daysArr)
                put("windows", windowsArr)
            }
            val fricObj = JSONObject().apply {
                put("level", g.friction.level.key)
                put("waitSec", g.friction.waitSeconds)
                put("math", g.friction.requireMath)
                put("phrase", g.friction.requirePhrase)
                put("reason", g.friction.requireReason)
                put("minReasonLen", g.friction.minReasonLength)
                put("confirm", g.friction.requireFinalConfirm)
                put("confirmWaitSec", g.friction.finalConfirmWaitSeconds)
                put("lockStrict", g.friction.lockDuringStrictSchedule)
            }
            array.put(
                JSONObject().apply {
                    put("id", g.id)
                    put("name", g.name)
                    put("colorKey", g.colorKey)
                    put("enabled", g.enabled)
                    put("packages", pkgs)
                    put("rules", rulesObj)
                    put("schedule", schedObj)
                    put("friction", fricObj)
                    put("pausedUntilMs", g.pausedUntilMs)
                    put("detoxUntilMs", g.detoxUntilMs)
                }
            )
        }
        prefs.edit().putString(KEY_APP_GROUPS_JSON, array.toString()).apply()
    }

    fun ensureDefaultGroupsInitialized(): List<AppGroup> {
        val existing = getAppGroups()
        if (existing.isNotEmpty()) return existing
        val legacyBlocked = getBlockedPackages()
        val defaults = listOf(
            AppGroup(
                id = "social",
                name = "Mạng xã hội",
                colorKey = "coral",
                enabled = true,
                packages = legacyBlocked,
                rules = ScreenZenRules(
                    mode = BlockMode.MINDFUL,
                    basePauseSeconds = 5,
                    extraPausePerOpenSeconds = 3,
                    maxSessionMinutes = 15,
                    maxDailyOpensPerApp = 5,
                    maxDailyMinutesPerApp = 30
                ),
                schedule = ScheduleConfig(false, false, 8, 0, 22, 0, DEFAULT_ACTIVE_DAYS),
                friction = GroupFrictionConfig.defaultFor(FrictionLevel.MEDIUM, lockDuringStrict = true)
            ),
            AppGroup(
                id = "video",
                name = "Giải trí & Video",
                colorKey = "violet",
                enabled = true,
                packages = emptySet(),
                rules = ScreenZenRules(
                    mode = BlockMode.MINDFUL,
                    basePauseSeconds = 3,
                    extraPausePerOpenSeconds = 2,
                    maxSessionMinutes = 20,
                    maxDailyOpensPerApp = 4,
                    maxDailyMinutesPerApp = 45
                ),
                schedule = ScheduleConfig(false, false, 8, 0, 22, 0, DEFAULT_ACTIVE_DAYS),
                friction = GroupFrictionConfig.defaultFor(FrictionLevel.GENTLE, lockDuringStrict = false)
            ),
            AppGroup(
                id = "shopping",
                name = "Mua sắm",
                colorKey = "amber",
                enabled = true,
                packages = emptySet(),
                rules = ScreenZenRules(
                    mode = BlockMode.MINDFUL,
                    basePauseSeconds = 8,
                    extraPausePerOpenSeconds = 4,
                    maxSessionMinutes = 10,
                    maxDailyOpensPerApp = 3,
                    maxDailyMinutesPerApp = 20
                ),
                schedule = ScheduleConfig(false, false, 8, 0, 22, 0, DEFAULT_ACTIVE_DAYS),
                friction = GroupFrictionConfig.defaultFor(FrictionLevel.HARD, lockDuringStrict = true)
            ),
            AppGroup(
                id = "games_night",
                name = "Game đêm",
                colorKey = "blue",
                enabled = true,
                packages = emptySet(),
                rules = ScreenZenRules(
                    mode = BlockMode.STRICT,
                    basePauseSeconds = 0,
                    extraPausePerOpenSeconds = 0,
                    maxSessionMinutes = 10,
                    maxDailyOpensPerApp = 2,
                    maxDailyMinutesPerApp = 30
                ),
                schedule = ScheduleConfig(true, true, 22, 0, 7, 0, DEFAULT_ACTIVE_DAYS),
                friction = GroupFrictionConfig.defaultFor(FrictionLevel.EXTREME, lockDuringStrict = true)
            )
        )
        saveAppGroups(defaults)
        return defaults
    }

    fun findGroupForPackage(packageName: String): AppGroup? {
        return getAppGroups().firstOrNull { it.packages.contains(packageName) }
    }

    fun findActiveGroupForPackage(packageName: String, nowMs: Long = System.currentTimeMillis()): AppGroup? {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val groups = getAppGroups()
        if (groups.isNotEmpty()) {
            val matched = groups.firstOrNull { it.packages.contains(packageName) } ?: return null
            if (GroupTimerHelper.isDetoxActiveNow(matched, nowMs)) return matched
            if (!matched.enabled || GroupTimerHelper.isPausedNow(matched, nowMs)) return null
            return if (ScheduleHelper.isWithinSchedule(matched.schedule, calendar)) matched else null
        }
        // Tương thích ngược nếu người dùng chưa chia nhóm.
        return if (getBlockedPackages().contains(packageName)) {
            AppGroup(
                id = "default",
                name = "Mặc định",
                colorKey = "teal",
                enabled = true,
                packages = getBlockedPackages(),
                rules = getScreenZenRules(),
                schedule = getScheduleConfig()
            )
        } else {
            null
        }
    }

    // --- Phiên mở tạm có hẹn giờ ---
    fun isTemporarilyUnlocked(packageName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val map = readUnlockedSessionsJson()
        val obj = map.optJSONObject(packageName) ?: return false
        return obj.optLong("exp", 0L) > nowMs
    }

    fun grantTimedSession(packageName: String, label: String, minutes: Int, nowMs: Long = System.currentTimeMillis()) {
        ensureTodayFresh(nowMs)
        val expiresAt = nowMs + minutes * 60_000L

        val sessions = readUnlockedSessionsJson()
        sessions.put(
            packageName,
            JSONObject().apply {
                put("label", label)
                put("exp", expiresAt)
                put("grantedAt", nowMs)
                put("grantedMin", minutes)
            }
        )

        val opensMap = readDailyMapJson(KEY_DAILY_OPENS_JSON)
        opensMap.put(packageName, opensMap.optInt(packageName, 0) + 1)

        val minsMap = readDailyMapJson(KEY_DAILY_MINUTES_JSON)
        minsMap.put(packageName, minsMap.optInt(packageName, 0) + minutes)

        prefs.edit()
            .putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString())
            .putString(KEY_DAILY_OPENS_JSON, opensMap.toString())
            .putString(KEY_DAILY_MINUTES_JSON, minsMap.toString())
            .apply()

        recordLogEvent(type = "UNLOCK", packageName = packageName, label = label, minutes = minutes, nowMs = nowMs)
    }

    /**
     * Khóa lại phiên mở tạm sớm và hoàn lại phần phút chưa dùng vào ngân sách hôm nay.
     * Trả về số phút đã được hoàn lại (0 nếu không có hoặc đã hết giờ).
     */
    fun revokeTimedSession(packageName: String, nowMs: Long = System.currentTimeMillis()): Int {
        val sessions = readUnlockedSessionsJson()
        val obj = sessions.optJSONObject(packageName)
        var refundMinutes = 0
        if (obj != null) {
            val exp = obj.optLong("exp", 0L)
            val grantedAt = obj.optLong("grantedAt", 0L)
            val grantedMin = obj.optInt("grantedMin", 0)
            if (exp > nowMs && grantedAt > 0L && grantedMin > 0 && isSameDayKey(nowMs) && isSameDayKey(grantedAt)) {
                val elapsedMs = (nowMs - grantedAt).coerceAtLeast(0L)
                val usedMin = ((elapsedMs + 59_999L) / 60_000L).toInt().coerceIn(1, grantedMin)
                refundMinutes = (grantedMin - usedMin).coerceAtLeast(0)
            }
        }
        sessions.remove(packageName)
        val editor = prefs.edit().putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString())
        if (refundMinutes > 0 && isSameDayKey(nowMs)) {
            val minsMap = readDailyMapJson(KEY_DAILY_MINUTES_JSON)
            val currentUsed = minsMap.optInt(packageName, 0)
            val updatedUsed = (currentUsed - refundMinutes).coerceAtLeast(0)
            minsMap.put(packageName, updatedUsed)
            editor.putString(KEY_DAILY_MINUTES_JSON, minsMap.toString())
        }
        editor.apply()
        return refundMinutes
    }

    fun revokeTimedSessionsForPackages(packages: Set<String>) {
        if (packages.isEmpty()) return
        val sessions = readUnlockedSessionsJson()
        for (pkg in packages) sessions.remove(pkg)
        prefs.edit().putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString()).apply()
    }

    fun getActiveSessions(nowMs: Long = System.currentTimeMillis()): List<ActiveSessionInfo> {
        val sessions = readUnlockedSessionsJson()
        val result = mutableListOf<ActiveSessionInfo>()
        val keys = sessions.keys()
        while (keys.hasNext()) {
            val pkg = keys.next()
            val obj = sessions.optJSONObject(pkg) ?: continue
            val exp = obj.optLong("exp", 0L)
            if (exp > nowMs) {
                result.add(ActiveSessionInfo(pkg, obj.optString("label", pkg), exp))
            }
        }
        return result.sortedBy { it.expiresAtMs }
    }

    fun getNextSessionExpiryMs(nowMs: Long = System.currentTimeMillis()): Long? {
        return getActiveSessions(nowMs).firstOrNull()?.expiresAtMs
    }

    /**
     * Tính mốc đánh thức tiếp theo gần nhất:
     * - Hết tạm nghỉ toàn cục
     * - Hết tạm dừng / Detox của từng nhóm
     * - Hết phiên mở tạm của từng app
     * - Vừa bước vào khung giờ chặn kế tiếp
     */
    fun getNextWakeupMs(nowMs: Long = System.currentTimeMillis()): Long? {
        val candidates = mutableListOf<Long>()
        val globalPause = getPausedUntilMs()
        if (globalPause > nowMs) candidates.add(globalPause)

        val groups = getAppGroups()
        for (g in groups) {
            if (g.pausedUntilMs > nowMs) candidates.add(g.pausedUntilMs)
            if (g.detoxUntilMs > nowMs) candidates.add(g.detoxUntilMs)
        }

        getNextSessionExpiryMs(nowMs)?.let { if (it > nowMs) candidates.add(it) }
        ScheduleHelper.findNextWindowStartMs(groups, nowMs)?.let { if (it > nowMs) candidates.add(it) }

        return candidates.minOrNull()
    }

    // --- Sao lưu & Khôi phục JSON ---
    fun exportBackupJson(nowMs: Long = System.currentTimeMillis()): String {
        val groupsJson = prefs.getString(KEY_APP_GROUPS_JSON, "[]") ?: "[]"
        val historyJson = prefs.getString(KEY_BLOCK_HISTORY_JSON, "[]") ?: "[]"
        return JSONObject().apply {
            put("app", "ColorOS Shield")
            put("backupVersion", 1)
            put("exportedAtMs", nowMs)
            put("blockingEnabled", isBlockingEnabled())
            put("appGroupsJson", groupsJson)
            put("statsDate", prefs.getString(KEY_STATS_DATE, ""))
            put("dailyOpensJson", prefs.getString(KEY_DAILY_OPENS_JSON, "{}"))
            put("dailyMinutesJson", prefs.getString(KEY_DAILY_MINUTES_JSON, "{}"))
            put("todayTurnbacks", prefs.getInt(KEY_TODAY_TURNBACKS, 0))
            put("streakDays", prefs.getInt(KEY_STREAK_DAYS, 0))
            put("lastStreakDate", prefs.getString(KEY_LAST_STREAK_DATE, ""))
            put("blockHistoryJson", historyJson)
        }.toString(2)
    }

    fun importBackupJson(rawJson: String, nowMs: Long = System.currentTimeMillis()): Result<Int> {
        return try {
            val root = JSONObject(rawJson)
            val groupsRaw = root.optString("appGroupsJson", "")
            if (groupsRaw.isBlank()) {
                return Result.failure(IllegalArgumentException("File sao lưu không có dữ liệu nhóm ứng dụng."))
            }
            val parsedArray = JSONArray(groupsRaw)
            if (parsedArray.length() == 0) {
                return Result.failure(IllegalArgumentException("File sao lưu không chứa nhóm nào."))
            }

            // Chống lách Detox bằng cách khôi phục file sao lưu cũ.
            val activeDetoxGroup = getAppGroups().firstOrNull { GroupTimerHelper.isDetoxActiveNow(it, nowMs) }
            if (activeDetoxGroup != null) {
                val rem = GroupTimerHelper.formatRemainingDuration(activeDetoxGroup.detoxUntilMs - nowMs)
                return Result.failure(
                    IllegalStateException("Nhóm “${activeDetoxGroup.name}” đang Detox khóa cứng (còn $rem), không thể ghi đè bằng bản sao lưu lúc này.")
                )
            }

            val editor = prefs.edit()
                .putString(KEY_APP_GROUPS_JSON, parsedArray.toString())
                .putBoolean(KEY_BLOCKING_ENABLED, root.optBoolean("blockingEnabled", true))
                .putLong(KEY_PAUSED_UNTIL_MS, 0L)
                .putString(KEY_BLOCK_HISTORY_JSON, root.optString("blockHistoryJson", "[]"))
                .putInt(KEY_STREAK_DAYS, root.optInt("streakDays", 0).coerceAtLeast(0))
                .putString(KEY_LAST_STREAK_DATE, root.optString("lastStreakDate", ""))

            val backupDate = root.optString("statsDate", "")
            if (backupDate.isNotBlank() && backupDate == formatDateKey(nowMs)) {
                editor.putString(KEY_STATS_DATE, backupDate)
                    .putString(KEY_DAILY_OPENS_JSON, root.optString("dailyOpensJson", "{}"))
                    .putString(KEY_DAILY_MINUTES_JSON, root.optString("dailyMinutesJson", "{}"))
                    .putInt(KEY_TODAY_TURNBACKS, root.optInt("todayTurnbacks", 0).coerceAtLeast(0))
            }
            editor.apply()

            Result.success(parsedArray.length())
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("File sao lưu không hợp lệ: ${e.message}"))
        }
    }

    // --- Thống kê ngày & chuỗi kỷ luật ---
    fun getDailyOpens(packageName: String, nowMs: Long = System.currentTimeMillis()): Int {
        if (!isSameDayKey(nowMs)) return 0
        return readDailyMapJson(KEY_DAILY_OPENS_JSON).optInt(packageName, 0)
    }

    fun getDailyMinutesUsed(packageName: String, nowMs: Long = System.currentTimeMillis()): Int {
        if (!isSameDayKey(nowMs)) return 0
        return readDailyMapJson(KEY_DAILY_MINUTES_JSON).optInt(packageName, 0)
    }

    fun getTotalMinutesUsedToday(nowMs: Long = System.currentTimeMillis()): Int {
        if (!isSameDayKey(nowMs)) return 0
        val obj = readDailyMapJson(KEY_DAILY_MINUTES_JSON)
        var sum = 0
        val keys = obj.keys()
        while (keys.hasNext()) {
            sum += obj.optInt(keys.next(), 0)
        }
        return sum
    }

    fun getTodayTurnBacks(nowMs: Long = System.currentTimeMillis()): Int {
        return if (isSameDayKey(nowMs)) prefs.getInt(KEY_TODAY_TURNBACKS, 0) else 0
    }

    fun getCurrentStreakDays(): Int = prefs.getInt(KEY_STREAK_DAYS, 0)

    fun recordTurnBack(packageName: String, label: String, nowMs: Long = System.currentTimeMillis()) {
        ensureTodayFresh(nowMs)
        val turnBacks = prefs.getInt(KEY_TODAY_TURNBACKS, 0) + 1
        val todayKey = formatDateKey(nowMs)
        val lastStreakDate = prefs.getString(KEY_LAST_STREAK_DATE, "")
        var streak = prefs.getInt(KEY_STREAK_DAYS, 0)

        if (lastStreakDate != todayKey) {
            val yesterdayKey = formatDateKey(nowMs - 86_400_000L)
            streak = if (lastStreakDate == yesterdayKey) streak + 1 else 1
        }

        prefs.edit()
            .putInt(KEY_TODAY_TURNBACKS, turnBacks)
            .putInt(KEY_STREAK_DAYS, streak)
            .putString(KEY_LAST_STREAK_DATE, todayKey)
            .apply()

        recordLogEvent(type = "TURN_BACK", packageName = packageName, label = label, minutes = 0, nowMs = nowMs)
    }

    fun recordLogEvent(
        type: String,
        packageName: String,
        label: String,
        minutes: Int,
        nowMs: Long = System.currentTimeMillis(),
        reason: String = ""
    ) {
        ensureTodayFresh(nowMs)
        val array = JSONArray()
        array.put(
            JSONObject().apply {
                put("type", type)
                put("pkg", packageName)
                put("label", label)
                put("min", minutes)
                put("ts", nowMs)
                put("reason", reason)
            }
        )
        for (item in getBlockHistory().take(MAX_HISTORY_ITEMS - 1)) {
            array.put(
                JSONObject().apply {
                    put("type", item.type)
                    put("pkg", item.packageName)
                    put("label", item.label)
                    put("min", item.minutes)
                    put("ts", item.timestampMs)
                    put("reason", item.reason)
                }
            )
        }
        prefs.edit().putString(KEY_BLOCK_HISTORY_JSON, array.toString()).apply()
    }

    fun getBlockHistory(): List<BlockLogEntry> {
        val raw = prefs.getString(KEY_BLOCK_HISTORY_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkg = obj.optString("pkg")
                    if (pkg.isBlank()) continue
                    add(
                        BlockLogEntry(
                            type = obj.optString("type", "BLOCK"),
                            packageName = pkg,
                            label = obj.optString("label", pkg),
                            minutes = obj.optInt("min", 0),
                            timestampMs = obj.optLong("ts", 0L),
                            reason = obj.optString("reason", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun resetTodayStats() {
        prefs.edit()
            .putString(KEY_DAILY_OPENS_JSON, "{}")
            .putString(KEY_DAILY_MINUTES_JSON, "{}")
            .putInt(KEY_TODAY_TURNBACKS, 0)
            .apply()
    }

    fun clearBlockHistory() {
        prefs.edit().remove(KEY_BLOCK_HISTORY_JSON).apply()
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun isSameDayKey(nowMs: Long): Boolean {
        return prefs.getString(KEY_STATS_DATE, "") == formatDateKey(nowMs)
    }

    private fun ensureTodayFresh(nowMs: Long) {
        val today = formatDateKey(nowMs)
        if (prefs.getString(KEY_STATS_DATE, "") != today) {
            prefs.edit()
                .putString(KEY_STATS_DATE, today)
                .putString(KEY_DAILY_OPENS_JSON, "{}")
                .putString(KEY_DAILY_MINUTES_JSON, "{}")
                .putInt(KEY_TODAY_TURNBACKS, 0)
                .apply()
        }
    }

    private fun readUnlockedSessionsJson(): JSONObject {
        val raw = prefs.getString(KEY_UNLOCKED_SESSIONS_JSON, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun readDailyMapJson(key: String): JSONObject {
        val raw = prefs.getString(key, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun formatDateKey(timeMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timeMs))
    }

    companion object {
        const val PREFS_NAME = "coloros_shield_prefs"
        const val KEY_BLOCKING_ENABLED = "blocking_enabled"
        const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        const val KEY_APP_GROUPS_JSON = "app_groups_json"
        const val KEY_FRICTION_LEVEL = "friction_level"
        const val KEY_FRICTION_LOCK_STRICT = "friction_lock_strict"
        const val KEY_PAUSED_UNTIL_MS = "paused_until_ms"
        const val KEY_UNLOCKED_SESSIONS_JSON = "unlocked_sessions_json"

        const val KEY_BLOCK_MODE = "block_mode"
        const val KEY_BASE_PAUSE_SEC = "base_pause_sec"
        const val KEY_EXTRA_PAUSE_SEC = "extra_pause_sec"
        const val KEY_MAX_SESSION_MIN = "max_session_min"
        const val KEY_MAX_DAILY_OPENS = "max_daily_opens"
        const val KEY_MAX_DAILY_MINUTES = "max_daily_minutes"

        const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
        const val KEY_SCHEDULE_STRICT = "schedule_strict"
        const val KEY_SCHEDULE_START_HOUR = "schedule_start_hour"
        const val KEY_SCHEDULE_START_MINUTE = "schedule_start_minute"
        const val KEY_SCHEDULE_END_HOUR = "schedule_end_hour"
        const val KEY_SCHEDULE_END_MINUTE = "schedule_end_minute"
        const val KEY_SCHEDULE_DAYS = "schedule_days"

        const val KEY_STATS_DATE = "stats_date"
        const val KEY_DAILY_OPENS_JSON = "daily_opens_json"
        const val KEY_DAILY_MINUTES_JSON = "daily_minutes_json"
        const val KEY_TODAY_TURNBACKS = "today_turnbacks"
        const val KEY_STREAK_DAYS = "streak_days"
        const val KEY_LAST_STREAK_DATE = "last_streak_date"
        const val KEY_BLOCK_HISTORY_JSON = "block_history_json"

        private const val MAX_HISTORY_ITEMS = 200

        val DEFAULT_ACTIVE_DAYS: Set<Int> = setOf(
            Calendar.MONDAY,
            Calendar.TUESDAY,
            Calendar.WEDNESDAY,
            Calendar.THURSDAY,
            Calendar.FRIDAY,
            Calendar.SATURDAY,
            Calendar.SUNDAY
        )

        @Volatile
        private var instance: PrefsManager? = null

        fun getInstance(context: Context): PrefsManager {
            return instance ?: synchronized(this) {
                instance ?: PrefsManager(context).also { instance = it }
            }
        }
    }
}
