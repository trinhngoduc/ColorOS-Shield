package com.coloros.shield

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class PrefsManager private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val logExecutor = Executors.newSingleThreadExecutor()
    private val historyLock = Any()

    @Volatile
    private var cachedHistory: List<BlockLogEntry>? = null

    private val appGroupsCacheLock = Any()
    @Volatile
    private var cachedAppGroupsRaw: String? = null
    @Volatile
    private var cachedAppGroups: List<AppGroup> = emptyList()
    @Volatile
    private var cachedAppGroupsAtMs: Long = 0L

    fun isBlockingEnabled(): Boolean = prefs.getBoolean(KEY_BLOCKING_ENABLED, true)

    fun setBlockingEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_BLOCKING_ENABLED, enabled)
        if (enabled) editor.putLong(KEY_PAUSED_UNTIL_MS, 0L)
        editor.apply()
        ShieldTileService.requestTileRefresh(appContext)
        ShieldWidgetUpdater.requestRefresh(appContext)
    }

    fun getPausedUntilMs(): Long = prefs.getLong(KEY_PAUSED_UNTIL_MS, 0L)

    fun isPaused(nowMs: Long = System.currentTimeMillis()): Boolean = getPausedUntilMs() > nowMs

    fun pauseForMinutes(minutes: Int) {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, System.currentTimeMillis() + minutes * 60_000L).apply()
        ShieldTileService.requestTileRefresh(appContext)
        ShieldWidgetUpdater.requestRefresh(appContext)
    }

    fun resumeNow() {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, 0L).apply()
        ShieldTileService.requestTileRefresh(appContext)
        ShieldWidgetUpdater.requestRefresh(appContext)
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

    fun findActiveDetoxGroup(nowMs: Long = System.currentTimeMillis()): AppGroup? {
        return getAppGroups().firstOrNull { GroupTimerHelper.isDetoxActiveNow(it, nowMs) }
    }

    fun hasActiveDetoxGroup(nowMs: Long = System.currentTimeMillis()): Boolean {
        return findActiveDetoxGroup(nowMs) != null
    }

    // --- Nghỉ khẩn cấp RIÊNG THEO TỪNG NHÓM (giới hạn & chờ liên tiếp độc lập) ---
    private fun readGroupEmergencyStatesMap(): JSONObject {
        return parseJsonObjectSafe(prefs.getString(KEY_GROUP_EMERGENCY_STATES_JSON, null))
    }

    private fun stateFromJson(obj: JSONObject?): EmergencyBreakRuntimeState {
        if (obj == null) return EmergencyBreakRuntimeState()
        return EmergencyBreakRuntimeState(
            dateKey = obj.optString("date", ""),
            usedCountToday = obj.optInt("usedCount", 0).coerceAtLeast(0),
            usedMinutesToday = obj.optInt("usedMinutes", 0).coerceAtLeast(0),
            activeUntilMs = obj.optLong("untilMs", 0L).coerceAtLeast(0L),
            startedAtMs = obj.optLong("startedAtMs", 0L).coerceAtLeast(0L),
            activeMinutes = obj.optInt("activeMinutes", 0).coerceAtLeast(0),
            lastEndedMs = obj.optLong("lastEndedMs", 0L).coerceAtLeast(0L)
        )
    }

    private fun stateToJson(state: EmergencyBreakRuntimeState): JSONObject {
        return JSONObject().apply {
            put("date", state.dateKey)
            put("usedCount", state.usedCountToday.coerceAtLeast(0))
            put("usedMinutes", state.usedMinutesToday.coerceAtLeast(0))
            put("untilMs", state.activeUntilMs.coerceAtLeast(0L))
            put("startedAtMs", state.startedAtMs.coerceAtLeast(0L))
            put("activeMinutes", state.activeMinutes.coerceAtLeast(0))
            put("lastEndedMs", state.lastEndedMs.coerceAtLeast(0L))
        }
    }

    fun getGroupEmergencyState(groupId: String): EmergencyBreakRuntimeState {
        val map = readGroupEmergencyStatesMap()
        return stateFromJson(map.optJSONObject(groupId))
    }

    fun deleteGroupEmergencyState(groupId: String) {
        val map = readGroupEmergencyStatesMap()
        if (map.has(groupId)) {
            map.remove(groupId)
            prefs.edit().putString(KEY_GROUP_EMERGENCY_STATES_JSON, map.toString()).apply()
        }
    }

    fun clearExpiredEmergencyBreaks(nowMs: Long = System.currentTimeMillis()) {
        val map = readGroupEmergencyStatesMap()
        val keys = map.keys()
        var changed = false
        while (keys.hasNext()) {
            val gid = keys.next()
            val st = stateFromJson(map.optJSONObject(gid))
            if (st.activeUntilMs in 1L..nowMs) {
                val cleared = st.copy(
                    lastEndedMs = maxOf(st.lastEndedMs, st.activeUntilMs),
                    activeUntilMs = 0L,
                    startedAtMs = 0L,
                    activeMinutes = 0
                )
                map.put(gid, stateToJson(cleared))
                changed = true
            }
        }
        if (changed) {
            prefs.edit().putString(KEY_GROUP_EMERGENCY_STATES_JSON, map.toString()).apply()
            ShieldWidgetUpdater.requestRefresh(appContext)
        }
    }

    fun isGroupEmergencyBreakActiveNow(
        group: AppGroup,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!group.emergencyBreak.enabled) return false
        val state = getGroupEmergencyState(group.id)
        return EmergencyBreakLogic.isActiveNow(state.activeUntilMs, nowMs)
    }

    fun getGroupEmergencyBreakEligibility(
        group: AppGroup,
        nowMs: Long = System.currentTimeMillis()
    ): EmergencyBreakEligibility {
        val state = getGroupEmergencyState(group.id)
        val isDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        val isStrictSchedule = !isDetox &&
            group.enabled &&
            !GroupTimerHelper.isPausedNow(group, nowMs) &&
            ScheduleHelper.resolveActionAt(group, Calendar.getInstance().apply { timeInMillis = nowMs }) == WindowAction.STRICT
        return EmergencyBreakLogic.evaluateForGroup(
            config = group.emergencyBreak,
            state = state,
            todayDateKey = formatDateKey(nowMs),
            nowMs = nowMs,
            groupEnabled = group.enabled,
            isGroupDetoxActive = isDetox,
            isGroupStrictScheduleActive = isStrictSchedule
        )
    }

    fun getActiveEmergencyBreakGroups(nowMs: Long = System.currentTimeMillis()): List<Pair<AppGroup, Long>> {
        val map = readGroupEmergencyStatesMap()
        return getAppGroups().mapNotNull { group ->
            if (!group.emergencyBreak.enabled) return@mapNotNull null
            val untilMs = stateFromJson(map.optJSONObject(group.id)).activeUntilMs
            if (untilMs > nowMs) group to untilMs else null
        }.sortedBy { it.second }
    }

    fun startGroupEmergencyBreak(
        groupId: String,
        requestedMinutes: Int,
        reason: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): Int? {
        clearExpiredEmergencyBreaks(nowMs)
        val group = getAppGroups().firstOrNull { it.id == groupId } ?: return null
        val eligibility = getGroupEmergencyBreakEligibility(group, nowMs)
        if (!eligibility.allowed) return null
        val safeMinutes = EmergencyBreakLogic.clampBreakMinutes(requestedMinutes, eligibility.maxGrantableMinutes) ?: return null
        val today = formatDateKey(nowMs)
        val map = readGroupEmergencyStatesMap()
        val prev = stateFromJson(map.optJSONObject(groupId))
        val prevCount = if (prev.dateKey == today) prev.usedCountToday else 0
        val prevMinutes = if (prev.dateKey == today) prev.usedMinutesToday else 0
        val untilMs = nowMs + safeMinutes * 60_000L

        val updated = prev.copy(
            dateKey = today,
            usedCountToday = prevCount + 1,
            usedMinutesToday = prevMinutes + safeMinutes,
            activeUntilMs = untilMs,
            startedAtMs = nowMs,
            activeMinutes = safeMinutes
        )
        map.put(groupId, stateToJson(updated))
        prefs.edit().putString(KEY_GROUP_EMERGENCY_STATES_JSON, map.toString()).apply()

        recordLogEvent(
            type = "EMERGENCY",
            packageName = groupId,
            label = "Nghỉ khẩn cấp · ${group.name}",
            minutes = safeMinutes,
            nowMs = nowMs,
            reason = reason
        )
        ShieldWidgetUpdater.requestRefresh(appContext)
        return safeMinutes
    }

    fun endGroupEmergencyBreakEarly(
        groupId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val group = getAppGroups().firstOrNull { it.id == groupId }
        val map = readGroupEmergencyStatesMap()
        val st = stateFromJson(map.optJSONObject(groupId))
        if (st.activeUntilMs <= nowMs) {
            clearExpiredEmergencyBreaks(nowMs)
            return 0
        }
        val today = formatDateKey(nowMs)
        val refund = if (st.startedAtMs > 0L && formatDateKey(st.startedAtMs) == today) {
            EmergencyBreakLogic.computeEarlyEndRefundMinutes(st.startedAtMs, st.activeMinutes, nowMs)
        } else {
            0
        }
        val newUsedMinutes = if (st.dateKey == today && refund > 0) {
            (st.usedMinutesToday - refund).coerceAtLeast(0)
        } else {
            st.usedMinutesToday
        }
        val cleared = st.copy(
            usedMinutesToday = newUsedMinutes,
            lastEndedMs = maxOf(st.lastEndedMs, nowMs),
            activeUntilMs = 0L,
            startedAtMs = 0L,
            activeMinutes = 0
        )
        map.put(groupId, stateToJson(cleared))
        prefs.edit().putString(KEY_GROUP_EMERGENCY_STATES_JSON, map.toString()).apply()

        val groupName = group?.name ?: groupId
        recordLogEvent(
            type = "EMERGENCY",
            packageName = groupId,
            label = "Kết thúc sớm · $groupName",
            minutes = refund,
            nowMs = nowMs,
            reason = if (refund > 0) "Hoàn lại ${refund}p chưa dùng" else ""
        )
        ShieldWidgetUpdater.requestRefresh(appContext)
        return refund
    }

    fun isGroupExemptByEmergencyBreak(group: AppGroup, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!group.emergencyBreak.enabled) return false
        val state = getGroupEmergencyState(group.id)
        if (!EmergencyBreakLogic.isActiveNow(state.activeUntilMs, nowMs)) return false
        val isDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        val isStrictSchedule = !isDetox &&
            group.enabled &&
            !GroupTimerHelper.isPausedNow(group, nowMs) &&
            ScheduleHelper.resolveActionAt(group, Calendar.getInstance().apply { timeInMillis = nowMs }) == WindowAction.STRICT
        return EmergencyBreakLogic.isGroupExemptDuringBreak(
            config = group.emergencyBreak,
            isDetoxActive = isDetox,
            isStrictScheduleActive = isStrictSchedule
        )
    }

    private fun filterEnforcedGroups(groups: List<AppGroup>, nowMs: Long): List<AppGroup> {
        if (groups.isEmpty()) return emptyList()
        val statesMap = readGroupEmergencyStatesMap()
        if (statesMap.length() == 0) return groups
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return groups.filterNot { group ->
            if (!group.emergencyBreak.enabled) return@filterNot false
            val untilMs = stateFromJson(statesMap.optJSONObject(group.id)).activeUntilMs
            if (untilMs <= nowMs) return@filterNot false
            val isDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
            val isStrict = !isDetox &&
                group.enabled &&
                !GroupTimerHelper.isPausedNow(group, nowMs) &&
                ScheduleHelper.resolveActionAt(group, cal) == WindowAction.STRICT
            EmergencyBreakLogic.isGroupExemptDuringBreak(
                config = group.emergencyBreak,
                isDetoxActive = isDetox,
                isStrictScheduleActive = isStrict
            )
        }
    }

    fun getAppGroupsEnforcedNow(nowMs: Long = System.currentTimeMillis()): List<AppGroup> {
        return filterEnforcedGroups(getAppGroups(), nowMs)
    }

    fun isBlockingActiveNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        val groups = getAppGroups()
        val enforcedGroups = if (groups.isNotEmpty()) filterEnforcedGroups(groups, nowMs) else emptyList()

        // Bất biến an toàn: khi còn bất kỳ nhóm nào đang Detox và KHÔNG được miễn bởi nghỉ khẩn cấp của chính nhóm đó -> luôn chặn.
        if (enforcedGroups.any { GroupTimerHelper.isDetoxActiveNow(it, nowMs) }) return true
        if (!isBlockingEnabled()) return false
        if (isPaused(nowMs)) return false
        // Khi đã có cấu hình theo nhóm (v5+), chỉ tiếp tục chặn nếu còn ít nhất 1 nhóm bật chưa được miễn nghỉ khẩn cấp.
        if (groups.isNotEmpty()) return enforcedGroups.any { it.enabled }
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        return ScheduleHelper.isWithinSchedule(getScheduleConfig(), calendar)
    }

    fun getBlockedPackages(): Set<String> {
        val stored = prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet())
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun isSmartExcludeSubAppsEnabled(): Boolean {
        return prefs.getBoolean(KEY_SMART_EXCLUDE_SUB_APPS, true)
    }

    fun setSmartExcludeSubAppsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMART_EXCLUDE_SUB_APPS, enabled).apply()
    }

    fun getContentBlockConfig(): ContentBlockConfig {
        return ContentBlockConfig.fromJsonString(prefs.getString(KEY_CONTENT_BLOCK_JSON, null))
    }

    fun saveContentBlockConfig(config: ContentBlockConfig) {
        prefs.edit().putString(KEY_CONTENT_BLOCK_JSON, config.toJsonString()).apply()
    }

    fun getMonitoringMode(): MonitoringMode {
        return MonitoringMode.ACCESSIBILITY
    }

    fun setMonitoringMode(@Suppress("UNUSED_PARAMETER") mode: MonitoringMode) {
        prefs.edit().putString(KEY_MONITORING_MODE, MonitoringMode.ACCESSIBILITY.key).apply()
    }

    fun isAutoFallbackEnabled(): Boolean {
        return true
    }

    fun setAutoFallbackEnabled(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_FALLBACK_USAGE, true).apply()
    }

    // --- Câu nhắc tỉnh thức & Câu cam kết tùy chỉnh ---
    fun getCustomMindfulPrompts(): List<String> {
        return readStringListJson(KEY_CUSTOM_PROMPTS_JSON).ifEmpty { ScreenZenLogic.MINDFUL_PROMPTS }
    }

    fun saveCustomMindfulPrompts(prompts: List<String>) {
        val cleaned = prompts.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(20)
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_CUSTOM_PROMPTS_JSON).apply()
        } else {
            val arr = JSONArray().apply { cleaned.forEach { put(it) } }
            prefs.edit().putString(KEY_CUSTOM_PROMPTS_JSON, arr.toString()).apply()
        }
    }

    fun hasCustomMindfulPrompts(): Boolean = readStringListJson(KEY_CUSTOM_PROMPTS_JSON).isNotEmpty()

    fun getCustomPhrases(): List<String> {
        return readStringListJson(KEY_CUSTOM_PHRASES_JSON).ifEmpty { FrictionLogic.DEFAULT_PHRASES }
    }

    fun saveCustomPhrases(phrases: List<String>) {
        val cleaned = phrases.map { FrictionLogic.normalizePhrase(it) }
            .filter { it.length >= 8 }
            .distinct()
            .take(20)
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_CUSTOM_PHRASES_JSON).apply()
        } else {
            val arr = JSONArray().apply { cleaned.forEach { put(it) } }
            prefs.edit().putString(KEY_CUSTOM_PHRASES_JSON, arr.toString()).apply()
        }
    }

    fun hasCustomPhrases(): Boolean = readStringListJson(KEY_CUSTOM_PHRASES_JSON).isNotEmpty()

    // --- 4 nút thời gian khóa nhanh trên tiện ích màn hình chính ---
    fun getQuickLockPresetsMinutes(): List<Int> {
        val raw = prefs.getString(KEY_QUICK_LOCK_PRESETS_JSON, null)
            ?: return WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES
        return try {
            val arr = JSONArray(raw)
            val list = buildList(arr.length()) {
                for (i in 0 until arr.length()) add(arr.optInt(i, -1))
            }
            WidgetStateBuilder.sanitizeQuickLockPresets(list)
        } catch (_: Exception) {
            WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES
        }
    }

    fun saveQuickLockPresetsMinutes(minutesList: List<Int>) {
        val clean = WidgetStateBuilder.sanitizeQuickLockPresets(minutesList)
        val arr = JSONArray().apply { clean.forEach { put(it) } }
        prefs.edit().putString(KEY_QUICK_LOCK_PRESETS_JSON, arr.toString()).apply()
        ShieldWidgetUpdater.requestRefresh(appContext)
    }

    // --- Ghim nhóm hiển thị riêng cho từng tiện ích 2×1 ---
    fun getQuickLockBarGroupId(appWidgetId: Int): String? {
        if (appWidgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val raw = prefs.getString(KEY_QUICK_LOCK_BAR_WIDGET_GROUPS_JSON, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            obj.optString(appWidgetId.toString()).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun saveQuickLockBarGroupId(appWidgetId: Int, groupId: String) {
        if (appWidgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID || groupId.isBlank()) return
        val obj = try {
            JSONObject(prefs.getString(KEY_QUICK_LOCK_BAR_WIDGET_GROUPS_JSON, null) ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        obj.put(appWidgetId.toString(), groupId)
        prefs.edit().putString(KEY_QUICK_LOCK_BAR_WIDGET_GROUPS_JSON, obj.toString()).apply()
    }

    fun removeQuickLockBarGroupIds(appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val raw = prefs.getString(KEY_QUICK_LOCK_BAR_WIDGET_GROUPS_JSON, null) ?: return
        val obj = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }
        var changed = false
        for (id in appWidgetIds) {
            if (obj.has(id.toString())) {
                obj.remove(id.toString())
                changed = true
            }
        }
        if (changed) {
            prefs.edit().putString(KEY_QUICK_LOCK_BAR_WIDGET_GROUPS_JSON, obj.toString()).apply()
        }
    }

    private fun readStringListJson(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // --- Nhóm ứng dụng độc lập (AppGroup) ---
    fun getAppGroups(): List<AppGroup> {
        val raw = prefs.getString(KEY_APP_GROUPS_JSON, null) ?: return emptyList()
        val nowMs = System.currentTimeMillis()
        if (raw == cachedAppGroupsRaw && (nowMs - cachedAppGroupsAtMs) in 0L..APP_GROUPS_CACHE_TTL_MS) {
            return cachedAppGroups
        }
        synchronized(appGroupsCacheLock) {
            if (raw == cachedAppGroupsRaw && (nowMs - cachedAppGroupsAtMs) in 0L..APP_GROUPS_CACHE_TTL_MS) {
                return cachedAppGroups
            }
            val parsed = parseAppGroupsJson(raw, selfPackageToStrip = appContext.packageName, nowMs = nowMs)
            cachedAppGroupsRaw = raw
            cachedAppGroups = parsed
            cachedAppGroupsAtMs = nowMs
            return parsed
        }
    }

    private fun parseAppGroupsJson(
        raw: String,
        selfPackageToStrip: String?,
        nowMs: Long
    ): List<AppGroup> {
        val maxFutureMs = nowMs + GroupTimerHelper.MAX_CUSTOM_DAYS * 86_400_000L
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkgs = mutableSetOf<String>()
                    val pkgArr = obj.optJSONArray("packages")
                    if (pkgArr != null) {
                        for (j in 0 until pkgArr.length()) {
                            val p = pkgArr.optString(j).trim()
                            if (p.isNotBlank() && p != selfPackageToStrip) pkgs.add(p)
                        }
                    }
                    val rulesObj = obj.optJSONObject("rules")
                    val rules = if (rulesObj != null) {
                        ScreenZenRules(
                            mode = BlockMode.fromKey(rulesObj.optString("mode")),
                            basePauseSeconds = rulesObj.optInt("basePause", 5).coerceIn(0, 60),
                            extraPausePerOpenSeconds = rulesObj.optInt("extraPause", 3).coerceIn(0, 15),
                            maxSessionMinutes = rulesObj.optInt("maxSessionMin", 15).coerceIn(1, 120),
                            maxDailyOpensPerApp = rulesObj.optInt("maxDailyOpens", 5).coerceIn(0, 99),
                            maxDailyMinutesPerApp = rulesObj.optInt("maxDailyMinutes", 30).coerceIn(0, 480),
                            cooldownMinutes = rulesObj.optInt("cooldownMin", 0).coerceIn(0, 240)
                        )
                    } else {
                        getScreenZenRules()
                    }
                    val schedObj = obj.optJSONObject("schedule")
                    val schedule = if (schedObj != null) {
                        val legacyDays = mutableSetOf<Int>()
                        val dayArr = schedObj.optJSONArray("days")
                        if (dayArr != null) {
                            for (k in 0 until dayArr.length()) {
                                val d = dayArr.optInt(k)
                                if (d in Calendar.SUNDAY..Calendar.SATURDAY) legacyDays.add(d)
                            }
                        }
                        val safeLegacyDays = legacyDays.ifEmpty { DEFAULT_ACTIVE_DAYS }
                        val legacyStrict = schedObj.optBoolean("strict", false)
                        val legacyStartH = schedObj.optInt("startHour", 8).coerceIn(0, 23)
                        val legacyStartM = schedObj.optInt("startMinute", 0).coerceIn(0, 59)
                        val legacyEndH = schedObj.optInt("endHour", 22).coerceIn(0, 23)
                        val legacyEndM = schedObj.optInt("endMinute", 0).coerceIn(0, 59)

                        val parsedWindows = mutableListOf<ScheduleWindow>()
                        val windowsArr = schedObj.optJSONArray("windows")
                        if (windowsArr != null) {
                            for (w in 0 until windowsArr.length()) {
                                val wObj = windowsArr.optJSONObject(w) ?: continue
                                val wDays = mutableSetOf<Int>()
                                val wDayArr = wObj.optJSONArray("days")
                                if (wDayArr != null) {
                                    for (d in 0 until wDayArr.length()) {
                                        val day = wDayArr.optInt(d)
                                        if (day in Calendar.SUNDAY..Calendar.SATURDAY) wDays.add(day)
                                    }
                                }
                                val winStrict = wObj.optBoolean("strict", false)
                                val winAction = WindowAction.fromKey(
                                    wObj.optString("action", null),
                                    if (winStrict) WindowAction.STRICT else WindowAction.MINDFUL
                                )
                                parsedWindows.add(
                                    ScheduleWindow(
                                        id = wObj.optString("id", "win_${i}_$w").ifBlank { "win_${i}_$w" },
                                        startHour = wObj.optInt("startHour", 8).coerceIn(0, 23),
                                        startMinute = wObj.optInt("startMinute", 0).coerceIn(0, 59),
                                        endHour = wObj.optInt("endHour", 22).coerceIn(0, 23),
                                        endMinute = wObj.optInt("endMinute", 0).coerceIn(0, 59),
                                        activeDays = wDays.ifEmpty { DEFAULT_ACTIVE_DAYS },
                                        strictDuringWindow = winAction == WindowAction.STRICT,
                                        action = winAction,
                                        enabled = wObj.optBoolean("enabled", true),
                                        label = wObj.optString("label", "").trim().take(32)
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
                                    startHour = legacyStartH,
                                    startMinute = legacyStartM,
                                    endHour = legacyEndH,
                                    endMinute = legacyEndM,
                                    activeDays = safeLegacyDays,
                                    strictDuringWindow = legacyStrict,
                                    action = if (legacyStrict) WindowAction.STRICT else WindowAction.MINDFUL
                                )
                            )
                        }
                        val primary = finalWindows.first()
                        val outsideAction = WindowAction.fromKey(
                            schedObj.optString("outsideAction", null),
                            WindowAction.ALLOW
                        )
                        ScheduleConfig(
                            enabled = schedObj.optBoolean("enabled", false),
                            strictDuringSchedule = finalWindows.any { it.enabled && it.action == WindowAction.STRICT },
                            startHour = primary.startHour,
                            startMinute = primary.startMinute,
                            endHour = primary.endHour,
                            endMinute = primary.endMinute,
                            activeDays = primary.activeDays,
                            windows = finalWindows,
                            outsideAction = outsideAction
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
                    val safeId = obj.optString("id", "group_$i").ifBlank { "group_$i" }
                    val safeName = obj.optString("name", "Nhóm $i").trim().ifBlank { "Nhóm $i" }
                    val safeColor = obj.optString("colorKey", "teal").takeIf {
                        it == "coral" || it == "violet" || it == "amber" || it == "blue" || it == "teal"
                    } ?: "teal"
                    val webRules = mutableSetOf<String>()
                    val webArr = obj.optJSONArray("blockedWebRules")
                    if (webArr != null) {
                        for (wIdx in 0 until webArr.length()) {
                            ContentBlocker.normalizeCustomRule(webArr.optString(wIdx))?.let { webRules.add(it) }
                        }
                    }
                    val contentObj = obj.optJSONObject("contentRules")
                    val contentRules = if (contentObj != null) {
                        GroupContentRules(
                            blockYoutubeShorts = contentObj.optBoolean("blockYoutubeShorts", false),
                            blockFacebookReels = contentObj.optBoolean("blockFacebookReels", false),
                            blockInstagramReels = contentObj.optBoolean("blockInstagramReels", false),
                            blockZaloVideo = contentObj.optBoolean("blockZaloVideo", false),
                            blockShopeeVideo = contentObj.optBoolean("blockShopeeVideo", false),
                            blockWebFacebook = contentObj.optBoolean("blockWebFacebook", false),
                            blockWebInstagram = contentObj.optBoolean("blockWebInstagram", false),
                            blockWebTiktok = contentObj.optBoolean("blockWebTiktok", false),
                            blockWebYoutubeShorts = contentObj.optBoolean("blockWebYoutubeShorts", false),
                            action = ContentBlockAction.fromKey(contentObj.optString("action"))
                        )
                    } else {
                        GroupContentRules()
                    }
                    add(
                        AppGroup(
                            id = safeId,
                            name = safeName,
                            colorKey = safeColor,
                            enabled = obj.optBoolean("enabled", true),
                            packages = pkgs,
                            rules = rules,
                            schedule = schedule,
                            friction = friction,
                            pausedUntilMs = obj.optLong("pausedUntilMs", 0L).coerceIn(0L, maxFutureMs),
                            detoxUntilMs = obj.optLong("detoxUntilMs", 0L).coerceIn(0L, maxFutureMs),
                            blockedWebRules = webRules.take(ContentBlocker.MAX_CUSTOM_DOMAINS).toSet(),
                            contentRules = contentRules,
                            emergencyBreak = EmergencyBreakConfig.fromJsonObject(obj.optJSONObject("emergencyBreak"))
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAppGroups(groups: List<AppGroup>) {
        prefs.edit().putString(KEY_APP_GROUPS_JSON, serializeAppGroups(groups).toString()).apply()
        ShieldWidgetUpdater.requestRefresh(appContext)
    }

    private fun serializeAppGroups(groups: List<AppGroup>): JSONArray {
        val array = JSONArray()
        for (g in groups) {
            val pkgs = JSONArray().apply { g.packages.forEach { put(it) } }
            val rulesObj = JSONObject().apply {
                put("mode", g.rules.mode.key)
                put("basePause", g.rules.basePauseSeconds.coerceIn(0, 60))
                put("extraPause", g.rules.extraPausePerOpenSeconds.coerceIn(0, 15))
                put("maxSessionMin", g.rules.maxSessionMinutes.coerceIn(1, 120))
                put("maxDailyOpens", g.rules.maxDailyOpensPerApp.coerceIn(0, 99))
                put("maxDailyMinutes", g.rules.maxDailyMinutesPerApp.coerceIn(0, 480))
                put("cooldownMin", g.rules.cooldownMinutes.coerceIn(0, 240))
            }
            val windowsList = ScheduleHelper.effectiveWindows(g.schedule)
            val primaryWin = windowsList.first()
            val daysArr = JSONArray().apply { primaryWin.activeDays.forEach { put(it) } }
            val windowsArr = JSONArray().apply {
                for (win in windowsList) {
                    put(
                        JSONObject().apply {
                            put("id", win.id)
                            put("startHour", win.startHour.coerceIn(0, 23))
                            put("startMinute", win.startMinute.coerceIn(0, 59))
                            put("endHour", win.endHour.coerceIn(0, 23))
                            put("endMinute", win.endMinute.coerceIn(0, 59))
                            put("strict", win.action == WindowAction.STRICT)
                            put("action", win.action.key)
                            put("enabled", win.enabled)
                            put("label", win.label.trim().take(32))
                            put("days", JSONArray().apply { win.activeDays.forEach { put(it) } })
                        }
                    )
                }
            }
            val schedObj = JSONObject().apply {
                put("enabled", g.schedule.enabled)
                put("strict", windowsList.any { it.enabled && it.action == WindowAction.STRICT })
                put("outsideAction", g.schedule.outsideAction.key)
                put("startHour", primaryWin.startHour.coerceIn(0, 23))
                put("startMinute", primaryWin.startMinute.coerceIn(0, 59))
                put("endHour", primaryWin.endHour.coerceIn(0, 23))
                put("endMinute", primaryWin.endMinute.coerceIn(0, 59))
                put("days", daysArr)
                put("windows", windowsArr)
            }
            val fricObj = JSONObject().apply {
                put("level", g.friction.level.key)
                put("waitSec", g.friction.waitSeconds.coerceIn(0, 120))
                put("math", g.friction.requireMath)
                put("phrase", g.friction.requirePhrase)
                put("reason", g.friction.requireReason)
                put("minReasonLen", g.friction.minReasonLength.coerceIn(5, 80))
                put("confirm", g.friction.requireFinalConfirm)
                put("confirmWaitSec", g.friction.finalConfirmWaitSeconds.coerceIn(0, 30))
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
                    put("pausedUntilMs", g.pausedUntilMs.coerceAtLeast(0L))
                    put("detoxUntilMs", g.detoxUntilMs.coerceAtLeast(0L))
                    put("blockedWebRules", JSONArray().apply { g.blockedWebRules.sorted().forEach { put(it) } })
                    put(
                        "contentRules",
                        JSONObject().apply {
                            put("blockYoutubeShorts", g.contentRules.blockYoutubeShorts)
                            put("blockFacebookReels", g.contentRules.blockFacebookReels)
                            put("blockInstagramReels", g.contentRules.blockInstagramReels)
                            put("blockZaloVideo", g.contentRules.blockZaloVideo)
                            put("blockShopeeVideo", g.contentRules.blockShopeeVideo)
                            put("blockWebFacebook", g.contentRules.blockWebFacebook)
                            put("blockWebInstagram", g.contentRules.blockWebInstagram)
                            put("blockWebTiktok", g.contentRules.blockWebTiktok)
                            put("blockWebYoutubeShorts", g.contentRules.blockWebYoutubeShorts)
                            put("action", g.contentRules.action.key)
                        }
                    )
                    put("emergencyBreak", g.emergencyBreak.toJsonObject())
                }
            )
        }
        return array
    }

    fun ensureDefaultGroupsInitialized(): List<AppGroup> {
        val existing = getAppGroups()
        if (existing.isNotEmpty()) return existing
        val legacyBlocked = getBlockedPackages().filterNot { it == appContext.packageName }.toSet()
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
                schedule = ScheduleConfig(
                    enabled = true,
                    strictDuringSchedule = false,
                    startHour = 8,
                    startMinute = 0,
                    endHour = 22,
                    endMinute = 0,
                    activeDays = DEFAULT_ACTIVE_DAYS,
                    windows = listOf(
                        ScheduleWindow("win_social_0", 8, 0, 22, 0, DEFAULT_ACTIVE_DAYS, false, WindowAction.MINDFUL, true, "Khung kiểm soát")
                    ),
                    outsideAction = WindowAction.ALLOW
                ),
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
                schedule = ScheduleConfig(
                    enabled = true,
                    strictDuringSchedule = false,
                    startHour = 8,
                    startMinute = 0,
                    endHour = 22,
                    endMinute = 0,
                    activeDays = DEFAULT_ACTIVE_DAYS,
                    windows = listOf(
                        ScheduleWindow("win_video_0", 8, 0, 22, 0, DEFAULT_ACTIVE_DAYS, false, WindowAction.MINDFUL, true, "Khung kiểm soát")
                    ),
                    outsideAction = WindowAction.ALLOW
                ),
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
                schedule = ScheduleConfig(
                    enabled = true,
                    strictDuringSchedule = false,
                    startHour = 8,
                    startMinute = 0,
                    endHour = 22,
                    endMinute = 0,
                    activeDays = DEFAULT_ACTIVE_DAYS,
                    windows = listOf(
                        ScheduleWindow("win_shopping_0", 8, 0, 22, 0, DEFAULT_ACTIVE_DAYS, false, WindowAction.MINDFUL, true, "Khung kiểm soát")
                    ),
                    outsideAction = WindowAction.ALLOW
                ),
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
                schedule = ScheduleConfig(
                    enabled = true,
                    strictDuringSchedule = true,
                    startHour = 22,
                    startMinute = 0,
                    endHour = 7,
                    endMinute = 0,
                    activeDays = DEFAULT_ACTIVE_DAYS,
                    windows = listOf(
                        ScheduleWindow("win_games_night_0", 22, 0, 7, 0, DEFAULT_ACTIVE_DAYS, true, WindowAction.STRICT, true, "Giờ ngủ đêm")
                    ),
                    outsideAction = WindowAction.ALLOW
                ),
                friction = GroupFrictionConfig.defaultFor(FrictionLevel.EXTREME, lockDuringStrict = true)
            )
        )
        saveAppGroups(defaults)
        return defaults
    }

    fun findGroupForPackage(packageName: String): AppGroup? {
        return getAppGroups().firstOrNull { it.packages.contains(packageName) }
    }

    fun findAllActiveGroupsForPackage(packageName: String, nowMs: Long = System.currentTimeMillis()): List<AppGroup> {
        val groups = getAppGroupsEnforcedNow(nowMs)
        if (groups.isEmpty()) return emptyList()
        return ScheduleHelper.findAllActiveGroupsForPackage(groups, packageName, nowMs)
    }

    fun findActiveGroupForPackage(packageName: String, nowMs: Long = System.currentTimeMillis()): AppGroup? {
        val rawGroups = getAppGroups()
        if (rawGroups.isNotEmpty()) {
            val enforcedGroups = filterEnforcedGroups(rawGroups, nowMs)
            if (enforcedGroups.isEmpty()) return null
            return ScheduleHelper.findEffectiveActiveGroup(enforcedGroups, packageName, nowMs)
        }
        val legacyBlocked = getBlockedPackages()
        return if (legacyBlocked.contains(packageName)) {
            AppGroup(
                id = "default",
                name = "Mặc định",
                colorKey = "teal",
                enabled = true,
                packages = legacyBlocked,
                rules = getScreenZenRules(),
                schedule = getScheduleConfig()
            )
        } else {
            null
        }
    }

    fun hasAnyGroupWebRules(): Boolean {
        return getAppGroups().any {
            it.blockedWebRules.isNotEmpty() || it.contentRules.hasBuiltInWebEnabled()
        }
    }

    fun hasAnyGroupContentOrWebRules(): Boolean {
        return getAppGroups().any {
            it.blockedWebRules.isNotEmpty() || it.contentRules.hasAnyEnabled()
        }
    }

    fun monitoredInAppPackages(): Set<String> {
        return ScheduleHelper.monitoredInAppPackagesFor(getAppGroups())
    }

    fun findActiveGroupForWebRule(
        host: String,
        path: String,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<AppGroup, String>? {
        val groups = getAppGroupsEnforcedNow(nowMs)
        if (groups.isEmpty()) return null
        return ScheduleHelper.findEffectiveActiveGroupForWebRule(groups, host, path, nowMs)
    }

    // --- Phiên mở tạm có hẹn giờ ---
    fun isTemporarilyUnlocked(packageName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val map = readUnlockedSessionsJson()
        val obj = map.optJSONObject(packageName) ?: return false
        return obj.optLong("exp", 0L) > nowMs
    }

    fun pruneExpiredSessions(nowMs: Long = System.currentTimeMillis()) {
        val sessions = readUnlockedSessionsJson()
        val toRemove = mutableListOf<String>()
        val keys = sessions.keys()
        while (keys.hasNext()) {
            val pkg = keys.next()
            val obj = sessions.optJSONObject(pkg)
            if (obj == null || obj.optLong("exp", 0L) <= nowMs) {
                toRemove.add(pkg)
            }
        }
        if (toRemove.isNotEmpty()) {
            for (pkg in toRemove) sessions.remove(pkg)
            prefs.edit().putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString()).apply()
        }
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

        val endMap = readLastSessionEndMap()
        endMap.put(packageName, expiresAt)

        prefs.edit()
            .putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString())
            .putString(KEY_DAILY_OPENS_JSON, opensMap.toString())
            .putString(KEY_DAILY_MINUTES_JSON, minsMap.toString())
            .putString(KEY_LAST_SESSION_END_JSON, endMap.toString())
            .apply()

        bumpWeeklyStat(nowMs, deltaMinutes = minutes)
        recordLogEvent(type = "UNLOCK", packageName = packageName, label = label, minutes = minutes, nowMs = nowMs)
        ShieldWidgetUpdater.requestRefresh(appContext)
    }

    fun getCooldownRemainingMs(
        packageName: String,
        cooldownMinutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        if (cooldownMinutes <= 0) return 0L
        val lastEndMs = readLastSessionEndMap().optLong(packageName, 0L)
        return ScreenZenLogic.computeCooldownRemainingMs(lastEndMs, cooldownMinutes, nowMs)
    }

    private fun readLastSessionEndMap(): JSONObject {
        return try {
            val raw = prefs.getString(KEY_LAST_SESSION_END_JSON, null) ?: return JSONObject()
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    /**
     * Khóa lại phiên mở tạm sớm và hoàn lại phần phút chưa dùng vào ngân sách hôm nay.
     */
    fun revokeTimedSession(packageName: String, nowMs: Long = System.currentTimeMillis()): Int {
        return revokeTimedSessionsForPackages(setOf(packageName), nowMs)
    }

    fun revokeTimedSessionsForPackages(packages: Set<String>, nowMs: Long = System.currentTimeMillis()): Int {
        if (packages.isEmpty()) return 0
        val sessions = readUnlockedSessionsJson()
        val minsMap = if (isSameDayKey(nowMs)) readDailyMapJson(KEY_DAILY_MINUTES_JSON) else null
        val endMap = readLastSessionEndMap()
        var endMapChanged = false
        var totalRefund = 0
        var changed = false

        for (pkg in packages) {
            val obj = sessions.optJSONObject(pkg) ?: continue
            changed = true
            val exp = obj.optLong("exp", 0L)
            val grantedAt = obj.optLong("grantedAt", 0L)
            val grantedMin = obj.optInt("grantedMin", 0)
            if (exp > nowMs) {
                // Cập nhật mốc kết thúc về đúng thời điểm khóa sớm để cooldown tính ngay từ lúc này
                // (tránh lách cooldown trong phần thời gian còn lại hoặc dính cooldown ma về sau).
                endMap.put(pkg, nowMs)
                endMapChanged = true
            }
            if (exp > nowMs && grantedAt > 0L && grantedMin > 0 && minsMap != null && isSameDayKey(grantedAt)) {
                val elapsedMs = (nowMs - grantedAt).coerceAtLeast(0L)
                val usedMin = ((elapsedMs + 59_999L) / 60_000L).toInt().coerceIn(1, grantedMin)
                val refund = (grantedMin - usedMin).coerceAtLeast(0)
                if (refund > 0) {
                    val currentUsed = minsMap.optInt(pkg, 0)
                    minsMap.put(pkg, (currentUsed - refund).coerceAtLeast(0))
                    totalRefund += refund
                }
            }
            sessions.remove(pkg)
        }

        if (changed) {
            val editor = prefs.edit().putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString())
            if (endMapChanged) {
                editor.putString(KEY_LAST_SESSION_END_JSON, endMap.toString())
            }
            if (totalRefund > 0 && minsMap != null) {
                editor.putString(KEY_DAILY_MINUTES_JSON, minsMap.toString())
            }
            editor.apply()
            if (totalRefund > 0) {
                bumpWeeklyStat(nowMs, deltaMinutes = -totalRefund)
            }
            ShieldWidgetUpdater.requestRefresh(appContext)
        }
        return totalRefund
    }

    fun getActiveSessions(nowMs: Long = System.currentTimeMillis()): List<ActiveSessionInfo> {
        val sessions = readUnlockedSessionsJson()
        val result = mutableListOf<ActiveSessionInfo>()
        val expiredKeys = mutableListOf<String>()
        val keys = sessions.keys()
        while (keys.hasNext()) {
            val pkg = keys.next()
            val obj = sessions.optJSONObject(pkg)
            val exp = obj?.optLong("exp", 0L) ?: 0L
            if (obj != null && exp > nowMs) {
                result.add(ActiveSessionInfo(pkg, obj.optString("label", pkg), exp))
            } else {
                expiredKeys.add(pkg)
            }
        }
        if (expiredKeys.isNotEmpty()) {
            for (pkg in expiredKeys) sessions.remove(pkg)
            prefs.edit().putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString()).apply()
        }
        return result.sortedBy { it.expiresAtMs }
    }

    fun getNextSessionExpiryMs(nowMs: Long = System.currentTimeMillis()): Long? {
        return getActiveSessions(nowMs).firstOrNull()?.expiresAtMs
    }

    fun getNextWakeupMs(nowMs: Long = System.currentTimeMillis()): Long? {
        val candidates = mutableListOf<Long>()
        val globalPause = getPausedUntilMs()
        if (globalPause > nowMs) candidates.add(globalPause)

        val groups = getAppGroups()
        val emergencyMap = readGroupEmergencyStatesMap()
        for (g in groups) {
            if (g.pausedUntilMs > nowMs) candidates.add(g.pausedUntilMs)
            if (g.detoxUntilMs > nowMs) candidates.add(g.detoxUntilMs)
            val emUntil = stateFromJson(emergencyMap.optJSONObject(g.id)).activeUntilMs
            if (emUntil > nowMs) candidates.add(emUntil)
        }

        getNextSessionExpiryMs(nowMs)?.let { if (it > nowMs) candidates.add(it) }
        ScheduleHelper.findNextWindowStartMs(groups, nowMs)?.let { if (it > nowMs) candidates.add(it) }

        return candidates.minOrNull()
    }

    // --- Sao lưu & Khôi phục JSON ---
    fun exportBackupJson(nowMs: Long = System.currentTimeMillis()): String {
        val groupsJson = serializeAppGroups(getAppGroups()).toString()
        val historyJson = serializeHistory(getBlockHistory()).toString()
        val promptsArr = JSONArray().apply { readStringListJson(KEY_CUSTOM_PROMPTS_JSON).forEach { put(it) } }
        val phrasesArr = JSONArray().apply { readStringListJson(KEY_CUSTOM_PHRASES_JSON).forEach { put(it) } }
        return JSONObject().apply {
            put("app", "ColorOS Shield")
            put("backupVersion", 2)
            put("exportedAtMs", nowMs)
            put("blockingEnabled", isBlockingEnabled())
            put("smartExcludeSubApps", isSmartExcludeSubAppsEnabled())
            put("contentBlockJson", getContentBlockConfig().toJsonString())
            put("monitoringMode", getMonitoringMode().key)
            put("autoFallbackUsage", isAutoFallbackEnabled())
            put("appGroupsJson", groupsJson)
            put("statsDate", prefs.getString(KEY_STATS_DATE, ""))
            put("dailyOpensJson", prefs.getString(KEY_DAILY_OPENS_JSON, "{}"))
            put("dailyMinutesJson", prefs.getString(KEY_DAILY_MINUTES_JSON, "{}"))
            put("todayTurnbacks", prefs.getInt(KEY_TODAY_TURNBACKS, 0))
            put("streakDays", prefs.getInt(KEY_STREAK_DAYS, 0))
            put("lastStreakDate", prefs.getString(KEY_LAST_STREAK_DATE, ""))
            put("weeklyStatsJson", prefs.getString(KEY_WEEKLY_STATS_JSON, "{}"))
            put("customPromptsJson", promptsArr.toString())
            put("customPhrasesJson", phrasesArr.toString())
            put("quickLockPresetsJson", JSONArray().apply { getQuickLockPresetsMinutes().forEach { put(it) } }.toString())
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
            val parsedGroups = parseAppGroupsJson(groupsRaw, selfPackageToStrip = appContext.packageName, nowMs = nowMs)
            if (parsedGroups.isEmpty()) {
                return Result.failure(IllegalArgumentException("File sao lưu không chứa nhóm hợp lệ nào."))
            }

            // Chống lách Detox hoặc khung giờ khóa cứng bằng cách khôi phục file sao lưu cũ.
            val lockedGroup = FrictionLogic.findActiveStrictGroup(getAppGroups(), nowMs = nowMs)
            if (lockedGroup != null) {
                return if (GroupTimerHelper.isDetoxActiveNow(lockedGroup, nowMs)) {
                    val rem = GroupTimerHelper.formatRemainingDuration(lockedGroup.detoxUntilMs - nowMs)
                    Result.failure(
                        IllegalStateException("Nhóm “${lockedGroup.name}” đang Detox khóa cứng (còn $rem), không thể ghi đè bằng bản sao lưu lúc này.")
                    )
                } else {
                    Result.failure(
                        IllegalStateException("Nhóm “${lockedGroup.name}” đang trong giờ khóa cứng, không thể ghi đè bằng bản sao lưu lúc này.")
                    )
                }
            }

            val safeHistoryRaw = root.optString("blockHistoryJson", "[]")
            val sanitizedHistory = parseHistoryJson(safeHistoryRaw).take(MAX_HISTORY_ITEMS)
            val editor = prefs.edit()
                .putString(KEY_APP_GROUPS_JSON, serializeAppGroups(parsedGroups).toString())
                .putBoolean(KEY_BLOCKING_ENABLED, root.optBoolean("blockingEnabled", true))
                .putBoolean(KEY_SMART_EXCLUDE_SUB_APPS, root.optBoolean("smartExcludeSubApps", true))
                .putString(KEY_MONITORING_MODE, MonitoringMode.ACCESSIBILITY.key)
                .putBoolean(KEY_AUTO_FALLBACK_USAGE, true)
                .putLong(KEY_PAUSED_UNTIL_MS, 0L)
                .putString(KEY_BLOCK_HISTORY_JSON, serializeHistory(sanitizedHistory).toString())
                .putInt(KEY_STREAK_DAYS, root.optInt("streakDays", 0).coerceAtLeast(0))
                .putString(KEY_LAST_STREAK_DATE, root.optString("lastStreakDate", ""))

            val backupWeekly = root.optString("weeklyStatsJson", "")
            if (backupWeekly.isNotBlank()) {
                try {
                    JSONObject(backupWeekly)
                    editor.putString(KEY_WEEKLY_STATS_JSON, backupWeekly)
                } catch (_: Exception) {
                    // Bỏ qua nếu dữ liệu thống kê tuần lỗi.
                }
            }

            val contentBlockRaw = root.optString("contentBlockJson", "")
            if (contentBlockRaw.isNotBlank()) {
                val parsedContent = ContentBlockConfig.fromJsonString(contentBlockRaw)
                editor.putString(KEY_CONTENT_BLOCK_JSON, parsedContent.toJsonString())
            }

            val customPromptsRaw = root.optString("customPromptsJson", "")
            if (customPromptsRaw.isNotBlank()) {
                try {
                    val arr = JSONArray(customPromptsRaw)
                    if (arr.length() > 0) editor.putString(KEY_CUSTOM_PROMPTS_JSON, arr.toString())
                } catch (_: Exception) {
                    // Bỏ qua nếu lỗi JSON.
                }
            }

            val customPhrasesRaw = root.optString("customPhrasesJson", "")
            if (customPhrasesRaw.isNotBlank()) {
                try {
                    val arr = JSONArray(customPhrasesRaw)
                    if (arr.length() > 0) editor.putString(KEY_CUSTOM_PHRASES_JSON, arr.toString())
                } catch (_: Exception) {
                    // Bỏ qua nếu lỗi JSON.
                }
            }

            val presetsRaw = root.optString("quickLockPresetsJson", "")
            if (presetsRaw.isNotBlank()) {
                try {
                    val arr = JSONArray(presetsRaw)
                    val list = buildList(arr.length()) { for (i in 0 until arr.length()) add(arr.optInt(i, -1)) }
                    val clean = WidgetStateBuilder.sanitizeQuickLockPresets(list)
                    editor.putString(KEY_QUICK_LOCK_PRESETS_JSON, JSONArray().apply { clean.forEach { put(it) } }.toString())
                } catch (_: Exception) {
                    // Bỏ qua nếu lỗi JSON.
                }
            }

            val backupDate = root.optString("statsDate", "")
            val todayKey = formatDateKey(nowMs)
            if (backupDate.isNotBlank() && backupDate == todayKey) {
                val existingOpens = if (isSameDayKey(nowMs)) jsonToIntMap(readDailyMapJson(KEY_DAILY_OPENS_JSON)) else emptyMap()
                val existingMins = if (isSameDayKey(nowMs)) jsonToIntMap(readDailyMapJson(KEY_DAILY_MINUTES_JSON)) else emptyMap()
                val incomingOpens = jsonToIntMap(parseJsonObjectSafe(root.optString("dailyOpensJson", "{}")))
                val incomingMins = jsonToIntMap(parseJsonObjectSafe(root.optString("dailyMinutesJson", "{}")))
                val mergedOpens = BackupQuotaHelper.mergeMaxCounts(existingOpens, incomingOpens)
                val mergedMins = BackupQuotaHelper.mergeMaxCounts(existingMins, incomingMins)
                val currentTurnbacks = if (isSameDayKey(nowMs)) prefs.getInt(KEY_TODAY_TURNBACKS, 0) else 0
                val mergedTurnbacks = maxOf(currentTurnbacks, root.optInt("todayTurnbacks", 0).coerceAtLeast(0))
                editor.putString(KEY_STATS_DATE, todayKey)
                    .putString(KEY_DAILY_OPENS_JSON, intMapToJson(mergedOpens).toString())
                    .putString(KEY_DAILY_MINUTES_JSON, intMapToJson(mergedMins).toString())
                    .putInt(KEY_TODAY_TURNBACKS, mergedTurnbacks)
            }
            editor.apply()

            synchronized(historyLock) {
                cachedHistory = sanitizedHistory
            }
            ShieldTileService.requestTileRefresh(appContext)
            ShieldWidgetUpdater.requestRefresh(appContext)
            Result.success(parsedGroups.size)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("File sao lưu không hợp lệ: ${e.message}"))
        }
    }

    // --- Thống kê ngày, 7 ngày & chuỗi kỷ luật ---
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

    fun getLast7DaysStats(nowMs: Long = System.currentTimeMillis()): List<DailyStatPoint> {
        val weekly = readDailyMapJson(KEY_WEEKLY_STATS_JSON)
        val dayFmt = SimpleDateFormat("dd/MM", Locale.US)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val result = mutableListOf<DailyStatPoint>()
        for (offset in 6 downTo 0) {
            val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val key = formatDateKey(c.timeInMillis)
            val label = if (offset == 0) "Nay" else dayFmt.format(c.time)
            val entry = weekly.optJSONObject(key)
            val turnBacks = entry?.optInt("turnBacks", 0)
                ?: if (offset == 0) getTodayTurnBacks(nowMs) else 0
            val minutesUsed = entry?.optInt("minutesUsed", 0)
                ?: if (offset == 0) getTotalMinutesUsedToday(nowMs) else 0
            val blocks = entry?.optInt("blocks", 0) ?: 0
            result.add(
                DailyStatPoint(
                    dateKey = key,
                    label = label,
                    turnBacks = turnBacks.coerceAtLeast(0),
                    minutesUsed = minutesUsed.coerceAtLeast(0),
                    blocks = blocks.coerceAtLeast(0)
                )
            )
        }
        return result
    }

    private fun bumpWeeklyStat(
        nowMs: Long,
        deltaTurnBacks: Int = 0,
        deltaMinutes: Int = 0,
        deltaBlocks: Int = 0
    ) {
        val todayKey = formatDateKey(nowMs)
        val weekly = readDailyMapJson(KEY_WEEKLY_STATS_JSON)
        val current = weekly.optJSONObject(todayKey) ?: JSONObject()
        current.put("turnBacks", (current.optInt("turnBacks", 0) + deltaTurnBacks).coerceAtLeast(0))
        current.put("minutesUsed", (current.optInt("minutesUsed", 0) + deltaMinutes).coerceAtLeast(0))
        current.put("blocks", (current.optInt("blocks", 0) + deltaBlocks).coerceAtLeast(0))
        weekly.put(todayKey, current)

        // Giữ tối đa 14 ngày gần nhất để JSON luôn gọn nhẹ.
        val keepKeys = mutableListOf<String>()
        val keys = weekly.keys()
        while (keys.hasNext()) keepKeys.add(keys.next())
        if (keepKeys.size > 14) {
            keepKeys.sorted().take(keepKeys.size - 14).forEach { weekly.remove(it) }
        }
        prefs.edit().putString(KEY_WEEKLY_STATS_JSON, weekly.toString()).apply()
    }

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

        bumpWeeklyStat(nowMs, deltaTurnBacks = 1)
        recordLogEvent(type = "TURN_BACK", packageName = packageName, label = label, minutes = 0, nowMs = nowMs)
        ShieldWidgetUpdater.requestRefresh(appContext)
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
        if (type == "BLOCK") {
            bumpWeeklyStat(nowMs, deltaBlocks = 1)
        }
        val entry = BlockLogEntry(
            type = type,
            packageName = packageName,
            label = label,
            minutes = minutes,
            timestampMs = nowMs,
            reason = reason
        )
        val snapshot = synchronized(historyLock) {
            val base = cachedHistory ?: parseHistoryJson(prefs.getString(KEY_BLOCK_HISTORY_JSON, null))
            val updated = (listOf(entry) + base).take(MAX_HISTORY_ITEMS)
            cachedHistory = updated
            updated
        }
        logExecutor.execute {
            prefs.edit().putString(KEY_BLOCK_HISTORY_JSON, serializeHistory(snapshot).toString()).apply()
        }
    }

    fun getBlockHistory(): List<BlockLogEntry> {
        synchronized(historyLock) {
            cachedHistory?.let { return it }
            val parsed = parseHistoryJson(prefs.getString(KEY_BLOCK_HISTORY_JSON, null))
            cachedHistory = parsed
            return parsed
        }
    }

    private fun parseHistoryJson(raw: String?): List<BlockLogEntry> {
        if (raw.isNullOrBlank()) return emptyList()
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

    private fun serializeHistory(entries: List<BlockLogEntry>): JSONArray {
        val array = JSONArray()
        for (item in entries.take(MAX_HISTORY_ITEMS)) {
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
        return array
    }

    fun resetTodayStats() {
        prefs.edit()
            .putString(KEY_DAILY_OPENS_JSON, "{}")
            .putString(KEY_DAILY_MINUTES_JSON, "{}")
            .putInt(KEY_TODAY_TURNBACKS, 0)
            .apply()
        ShieldWidgetUpdater.requestRefresh(appContext)
    }

    fun clearBlockHistory() {
        synchronized(historyLock) {
            cachedHistory = emptyList()
        }
        prefs.edit().remove(KEY_BLOCK_HISTORY_JSON).apply()
    }

    // --- Khóa chống gỡ cài đặt (7 lần trong 15 phút) ---

    fun isUninstallGuardEnabled(): Boolean {
        return prefs.getBoolean(KEY_UNINSTALL_GUARD_ENABLED, true)
    }

    fun setUninstallGuardEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_UNINSTALL_GUARD_ENABLED, enabled)
        if (!enabled) {
            editor.remove(KEY_UNINSTALL_ATTEMPT_TIMESTAMPS_JSON)
                .remove(KEY_UNINSTALL_UNLOCKED_UNTIL_MS)
                .remove(KEY_UNINSTALL_LAST_EVENT_MS)
        }
        editor.apply()
    }

    fun getUninstallAttemptTimestamps(nowMs: Long = System.currentTimeMillis()): List<Long> {
        val raw = prefs.getString(KEY_UNINSTALL_ATTEMPT_TIMESTAMPS_JSON, null) ?: return emptyList()
        val parsed = try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val value = array.optLong(i, 0L)
                    if (value > 0L) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
        return UninstallGuardHelper.pruneAttempts(parsed, nowMs)
    }

    fun getUninstallUnlockedUntilMs(): Long {
        return prefs.getLong(KEY_UNINSTALL_UNLOCKED_UNTIL_MS, 0L)
    }

    fun isUninstallUnlockedNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        return UninstallGuardHelper.isUnlockedNow(getUninstallUnlockedUntilMs(), nowMs)
    }

    fun recordUninstallAttempt(nowMs: Long = System.currentTimeMillis()): UninstallGuardHelper.AttemptEvaluation {
        val result = UninstallGuardHelper.evaluateAttempt(
            timestamps = getUninstallAttemptTimestamps(nowMs),
            lastEventMs = prefs.getLong(KEY_UNINSTALL_LAST_EVENT_MS, 0L),
            unlockedUntilMs = getUninstallUnlockedUntilMs(),
            nowMs = nowMs
        )
        val array = JSONArray()
        for (ts in result.attemptTimestamps) {
            array.put(ts)
        }
        prefs.edit()
            .putString(KEY_UNINSTALL_ATTEMPT_TIMESTAMPS_JSON, array.toString())
            .putLong(KEY_UNINSTALL_LAST_EVENT_MS, result.lastEventMs)
            .putLong(KEY_UNINSTALL_UNLOCKED_UNTIL_MS, result.unlockedUntilMs)
            .apply()
        return result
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
        return parseJsonObjectSafe(raw)
    }

    private fun parseJsonObjectSafe(raw: String?): JSONObject {
        if (raw.isNullOrBlank()) return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun jsonToIntMap(obj: JSONObject): Map<String, Int> {
        val map = linkedMapOf<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = obj.optInt(k, 0).coerceAtLeast(0)
        }
        return map
    }

    private fun intMapToJson(map: Map<String, Int>): JSONObject {
        return JSONObject().apply {
            for ((k, v) in map) {
                put(k, v.coerceAtLeast(0))
            }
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
        const val KEY_PAUSED_UNTIL_MS = "paused_until_ms"
        const val KEY_UNLOCKED_SESSIONS_JSON = "unlocked_sessions_json"
        const val KEY_LAST_SESSION_END_JSON = "last_session_end_json"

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
        const val KEY_WEEKLY_STATS_JSON = "weekly_stats_json"
        const val KEY_CUSTOM_PROMPTS_JSON = "custom_prompts_json"
        const val KEY_CUSTOM_PHRASES_JSON = "custom_phrases_json"
        const val KEY_QUICK_LOCK_PRESETS_JSON = "quick_lock_presets_json"
        const val KEY_QUICK_LOCK_BAR_WIDGET_GROUPS_JSON = "quick_lock_bar_widget_groups_json"
        const val KEY_BLOCK_HISTORY_JSON = "block_history_json"
        const val KEY_SMART_EXCLUDE_SUB_APPS = "smart_exclude_sub_apps"
        const val KEY_CONTENT_BLOCK_JSON = "content_block_json"
        const val KEY_MONITORING_MODE = "monitoring_mode"
        const val KEY_AUTO_FALLBACK_USAGE = "auto_fallback_usage_stats"
        const val KEY_UNINSTALL_GUARD_ENABLED = "uninstall_guard_enabled"
        const val KEY_UNINSTALL_ATTEMPT_TIMESTAMPS_JSON = "uninstall_attempt_timestamps_json"
        const val KEY_UNINSTALL_UNLOCKED_UNTIL_MS = "uninstall_unlocked_until_ms"
        const val KEY_UNINSTALL_LAST_EVENT_MS = "uninstall_last_event_ms"

        const val KEY_GROUP_EMERGENCY_STATES_JSON = "group_emergency_states_json"

        private const val APP_GROUPS_CACHE_TTL_MS = 60_000L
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
