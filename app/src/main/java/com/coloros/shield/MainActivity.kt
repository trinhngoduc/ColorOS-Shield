package com.coloros.shield

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.app.TimePickerDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Màn hình điều khiển chính ColorOS Shield:
 * - Công tắc Bật/Tắt chung + Tạm nghỉ 15 phút + Đếm số lần chặn hôm nay
 * - Trạng thái 3 thiết lập bắt buộc: Trợ năng, Overlay, Không tối ưu pin
 * - Thao tác nhanh: Lịch chặn, Nhật ký, Tự khởi chạy (ColorOS), Thử lớp phủ
 * - Ô tìm kiếm, lọc Tất cả/Đã chặn, bỏ chọn tất cả và danh sách ứng dụng đã cài
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var adapter: AppListAdapter
    private lateinit var previewOverlay: OverlayBlocker

    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnGrantAccessibility: MaterialButton
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnGrantBattery: MaterialButton

    private lateinit var switchMasterBlock: MaterialSwitch
    private lateinit var tvMasterState: TextView
    private lateinit var tvTodayStats: TextView
    private lateinit var btnSnooze15m: MaterialButton

    private lateinit var btnSchedule: MaterialButton
    private lateinit var btnHistory: MaterialButton
    private lateinit var btnAutoLaunch: MaterialButton
    private lateinit var btnTestOverlay: MaterialButton

    private lateinit var tvSelectedCount: TextView
    private lateinit var btnClearAllApps: MaterialButton
    private lateinit var btnFilterAll: MaterialButton
    private lateinit var btnFilterBlocked: MaterialButton
    private lateinit var etSearch: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var rvApps: RecyclerView
    private lateinit var tvEmptyState: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var allInstalledApps: List<AppEntry> = emptyList()
    private var currentQuery: String = ""
    private var showBlockedOnly: Boolean = false

    private val snoozeRefreshRunnable = object : Runnable {
        override fun run() {
            updateMasterStateLabel()
            if (prefs.isPaused()) {
                uiHandler.postDelayed(this, 15_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applySystemBarInsets(findViewById(R.id.rootContainer))

        prefs = PrefsManager.getInstance(applicationContext)
        previewOverlay = OverlayBlocker(
            context = this,
            onGoHomeRequested = { previewOverlay.hide() }
        )

        bindViews()
        setupMasterControls()
        setupPermissionButtons()
        setupQuickActions()
        setupAppFilters()
        setupAppList()
        setupSearchInput()
        loadInstalledApps()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatuses()
        updateMasterStateLabel()
        updateTodayStats()
        updateSelectedCount()
        uiHandler.removeCallbacks(snoozeRefreshRunnable)
        if (prefs.isPaused()) {
            uiHandler.postDelayed(snoozeRefreshRunnable, 15_000L)
        }
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(snoozeRefreshRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        previewOverlay.hide()
        uiHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
    }

    private fun applySystemBarInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun bindViews() {
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnGrantAccessibility = findViewById(R.id.btnGrantAccessibility)
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnGrantBattery = findViewById(R.id.btnGrantBattery)

        switchMasterBlock = findViewById(R.id.switchMasterBlock)
        tvMasterState = findViewById(R.id.tvMasterState)
        tvTodayStats = findViewById(R.id.tvTodayStats)
        btnSnooze15m = findViewById(R.id.btnSnooze15m)

        btnSchedule = findViewById(R.id.btnSchedule)
        btnHistory = findViewById(R.id.btnHistory)
        btnAutoLaunch = findViewById(R.id.btnAutoLaunch)
        btnTestOverlay = findViewById(R.id.btnTestOverlay)

        tvSelectedCount = findViewById(R.id.tvSelectedCount)
        btnClearAllApps = findViewById(R.id.btnClearAllApps)
        btnFilterAll = findViewById(R.id.btnFilterAll)
        btnFilterBlocked = findViewById(R.id.btnFilterBlocked)
        etSearch = findViewById(R.id.etSearchApps)
        progressBar = findViewById(R.id.progressLoadingApps)
        rvApps = findViewById(R.id.rvApps)
        tvEmptyState = findViewById(R.id.tvEmptyState)
    }

    private fun setupMasterControls() {
        switchMasterBlock.isChecked = prefs.isBlockingEnabled()
        updateMasterStateLabel()
        updateTodayStats()

        switchMasterBlock.setOnCheckedChangeListener { _, isChecked ->
            prefs.setBlockingEnabled(isChecked)
            updateMasterStateLabel()
        }

        btnSnooze15m.setOnClickListener {
            if (prefs.isPaused()) {
                prefs.resumeNow()
                uiHandler.removeCallbacks(snoozeRefreshRunnable)
                Toast.makeText(this, R.string.toast_resumed, Toast.LENGTH_SHORT).show()
            } else {
                prefs.pauseForMinutes(15)
                uiHandler.removeCallbacks(snoozeRefreshRunnable)
                uiHandler.postDelayed(snoozeRefreshRunnable, 15_000L)
                Toast.makeText(this, R.string.toast_snoozed_15m, Toast.LENGTH_SHORT).show()
            }
            updateMasterStateLabel()
        }
    }

    private fun updateMasterStateLabel() {
        val enabled = prefs.isBlockingEnabled()
        val pausedUntil = prefs.getPausedUntilMs()
        val now = System.currentTimeMillis()
        val schedule = prefs.getScheduleConfig()

        when {
            !enabled -> {
                tvMasterState.text = getString(R.string.master_state_off)
                tvMasterState.setTextColor(getColor(R.color.text_secondary))
                btnSnooze15m.visibility = View.GONE
            }
            pausedUntil > now -> {
                val minsLeft = ((pausedUntil - now + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                tvMasterState.text = getString(R.string.master_state_snoozed, minsLeft)
                tvMasterState.setTextColor(getColor(R.color.status_warning))
                btnSnooze15m.visibility = View.VISIBLE
                btnSnooze15m.text = getString(R.string.btn_resume_now)
            }
            schedule.enabled && !ScheduleHelper.isWithinSchedule(schedule) -> {
                tvMasterState.text = getString(
                    R.string.master_state_outside_schedule,
                    ScheduleHelper.formatTime(schedule.startHour, schedule.startMinute),
                    ScheduleHelper.formatTime(schedule.endHour, schedule.endMinute)
                )
                tvMasterState.setTextColor(getColor(R.color.status_warning))
                btnSnooze15m.visibility = View.VISIBLE
                btnSnooze15m.text = getString(R.string.btn_snooze_15m)
            }
            else -> {
                tvMasterState.text = if (schedule.enabled) {
                    getString(
                        R.string.master_state_on_scheduled,
                        ScheduleHelper.formatTime(schedule.startHour, schedule.startMinute),
                        ScheduleHelper.formatTime(schedule.endHour, schedule.endMinute)
                    )
                } else {
                    getString(R.string.master_state_on)
                }
                tvMasterState.setTextColor(getColor(R.color.status_ok))
                btnSnooze15m.visibility = View.VISIBLE
                btnSnooze15m.text = getString(R.string.btn_snooze_15m)
            }
        }
    }

    private fun updateTodayStats() {
        val count = prefs.getTodayBlockCount()
        tvTodayStats.text = getString(R.string.today_blocked_count, count)
    }

    private fun setupPermissionButtons() {
        btnGrantAccessibility.setOnClickListener {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
        }

        btnGrantOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
        }

        btnGrantBattery.setOnClickListener {
            ColorOSIntents.openBatteryOptimizationSettings(this)
        }
    }

    private fun setupQuickActions() {
        btnSchedule.setOnClickListener { showScheduleDialog() }
        btnHistory.setOnClickListener { showHistoryDialog() }
        btnAutoLaunch.setOnClickListener { ColorOSIntents.openAutoLaunchSettings(this) }
        btnTestOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_need_overlay_first, Toast.LENGTH_SHORT).show()
                btnGrantOverlay.performClick()
            } else {
                previewOverlay.show(
                    packageName = packageName,
                    appLabel = getString(R.string.app_name),
                    isPreviewMode = true
                )
            }
        }
    }

    private fun setupAppFilters() {
        updateFilterButtonStyles()
        btnFilterAll.setOnClickListener {
            showBlockedOnly = false
            updateFilterButtonStyles()
            filterApps()
        }
        btnFilterBlocked.setOnClickListener {
            showBlockedOnly = true
            updateFilterButtonStyles()
            filterApps()
        }
        btnClearAllApps.setOnClickListener {
            if (prefs.getBlockedPackages().isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_clear_all_title)
                .setMessage(R.string.dialog_clear_all_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_clear_all) { _, _ ->
                    prefs.clearAllBlockedPackages()
                    updateSelectedCount()
                    filterApps()
                    adapter.notifyDataSetChanged()
                }
                .show()
        }
    }

    private fun updateFilterButtonStyles() {
        btnFilterAll.isEnabled = showBlockedOnly
        btnFilterBlocked.isEnabled = !showBlockedOnly
        btnFilterAll.alpha = if (!showBlockedOnly) 1f else 0.72f
        btnFilterBlocked.alpha = if (showBlockedOnly) 1f else 0.72f
    }

    private fun showScheduleDialog() {
        val current = prefs.getScheduleConfig()
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_schedule, null)

        val switchEnabled = view.findViewById<MaterialSwitch>(R.id.switchScheduleEnabled)
        val btnStartTime = view.findViewById<MaterialButton>(R.id.btnPickStartTime)
        val btnEndTime = view.findViewById<MaterialButton>(R.id.btnPickEndTime)

        var startHour = current.startHour
        var startMinute = current.startMinute
        var endHour = current.endHour
        var endMinute = current.endMinute

        switchEnabled.isChecked = current.enabled
        btnStartTime.text = ScheduleHelper.formatTime(startHour, startMinute)
        btnEndTime.text = ScheduleHelper.formatTime(endHour, endMinute)

        val dayChecks = mapOf(
            Calendar.MONDAY to view.findViewById<CheckBox>(R.id.cbDayMon),
            Calendar.TUESDAY to view.findViewById<CheckBox>(R.id.cbDayTue),
            Calendar.WEDNESDAY to view.findViewById<CheckBox>(R.id.cbDayWed),
            Calendar.THURSDAY to view.findViewById<CheckBox>(R.id.cbDayThu),
            Calendar.FRIDAY to view.findViewById<CheckBox>(R.id.cbDayFri),
            Calendar.SATURDAY to view.findViewById<CheckBox>(R.id.cbDaySat),
            Calendar.SUNDAY to view.findViewById<CheckBox>(R.id.cbDaySun)
        )
        for ((day, cb) in dayChecks) {
            cb.isChecked = current.activeDays.contains(day)
        }

        btnStartTime.setOnClickListener {
            TimePickerDialog(this, { _, hour, minute ->
                startHour = hour
                startMinute = minute
                btnStartTime.text = ScheduleHelper.formatTime(hour, minute)
            }, startHour, startMinute, true).show()
        }

        btnEndTime.setOnClickListener {
            TimePickerDialog(this, { _, hour, minute ->
                endHour = hour
                endMinute = minute
                btnEndTime.text = ScheduleHelper.formatTime(hour, minute)
            }, endHour, endMinute, true).show()
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.schedule_dialog_title)
            .setView(view)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                val selectedDays = dayChecks.filterValues { it.isChecked }.keys.toSet()
                prefs.saveScheduleConfig(
                    ScheduleConfig(
                        enabled = switchEnabled.isChecked,
                        startHour = startHour,
                        startMinute = startMinute,
                        endHour = endHour,
                        endMinute = endMinute,
                        activeDays = selectedDays.ifEmpty { PrefsManager.DEFAULT_ACTIVE_DAYS }
                    )
                )
                updateMasterStateLabel()
                Toast.makeText(this, R.string.toast_schedule_saved, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showHistoryDialog() {
        val entries = prefs.getBlockHistory()
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_history, null)
        val container = view.findViewById<LinearLayout>(R.id.historyContainer)
        val tvEmpty = view.findViewById<TextView>(R.id.tvHistoryEmpty)

        if (entries.isEmpty()) {
            tvEmpty.visibility = View.VISIBLE
        } else {
            tvEmpty.visibility = View.GONE
            val formatter = SimpleDateFormat("HH:mm · dd/MM", Locale.getDefault())
            for (item in entries) {
                val row = TextView(this).apply {
                    text = "${item.label}\n${item.packageName} · ${formatter.format(Date(item.timestampMs))}"
                    textSize = 13f
                    setTextColor(getColor(R.color.text_primary))
                    setPadding(0, 14, 0, 14)
                }
                container.addView(row)
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1
                    )
                    setBackgroundColor(getColor(R.color.divider_color))
                }
                container.addView(divider)
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.history_dialog_title, prefs.getTodayBlockCount()))
            .setView(view)
            .setNeutralButton(R.string.btn_clear_history) { _, _ ->
                prefs.clearBlockHistory()
                updateTodayStats()
                Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton(R.string.btn_close, null)
            .show()
    }

    private fun refreshPermissionStatuses() {
        val accessibilityGranted = isAccessibilityServiceEnabled()
        val overlayGranted = Settings.canDrawOverlays(this)
        val batteryUnrestricted = ColorOSIntents.isIgnoringBatteryOptimizations(this)

        applyPermissionRow(
            granted = accessibilityGranted,
            tvStatus = tvAccessibilityStatus,
            btnAction = btnGrantAccessibility,
            okText = R.string.status_granted,
            missingText = R.string.status_missing
        )
        applyPermissionRow(
            granted = overlayGranted,
            tvStatus = tvOverlayStatus,
            btnAction = btnGrantOverlay,
            okText = R.string.status_granted,
            missingText = R.string.status_missing
        )
        applyPermissionRow(
            granted = batteryUnrestricted,
            tvStatus = tvBatteryStatus,
            btnAction = btnGrantBattery,
            okText = R.string.status_battery_ok,
            missingText = R.string.status_battery_restricted
        )
    }

    private fun applyPermissionRow(
        granted: Boolean,
        tvStatus: TextView,
        btnAction: MaterialButton,
        okText: Int,
        missingText: Int
    ) {
        if (granted) {
            tvStatus.text = getString(okText)
            tvStatus.setTextColor(getColor(R.color.status_ok))
            btnAction.text = getString(R.string.btn_open_settings)
        } else {
            tvStatus.text = getString(missingText)
            tvStatus.setTextColor(getColor(R.color.status_missing))
            btnAction.text = getString(R.string.btn_grant_permission)
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponent = ComponentName(this, AppBlockerService::class.java)
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val expectedFlat = expectedComponent.flattenToString()
        val expectedShort = expectedComponent.flattenToShortString()
        return enabledServices.split(':').any { entry ->
            entry.equals(expectedFlat, ignoreCase = true) ||
                entry.equals(expectedShort, ignoreCase = true)
        }
    }

    private fun setupAppList() {
        adapter = AppListAdapter(
            isBlockedProvider = { pkg -> prefs.isPackageBlocked(pkg) },
            onToggleBlocked = { pkg, shouldBlock ->
                prefs.setPackageBlocked(pkg, shouldBlock)
                updateSelectedCount()
                if (showBlockedOnly && !shouldBlock) {
                    filterApps()
                }
            }
        )
        rvApps.layoutManager = LinearLayoutManager(this)
        rvApps.adapter = adapter
        updateSelectedCount()
    }

    private fun setupSearchInput() {
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim().orEmpty()
                filterApps()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun loadInstalledApps() {
        progressBar.visibility = View.VISIBLE
        rvApps.visibility = View.GONE
        tvEmptyState.visibility = View.GONE

        executor.execute {
            val pm = packageManager
            val launchIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }

            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    launchIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
            }

            val uniqueApps = linkedMapOf<String, AppEntry>()
            for (info in resolveInfos) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == packageName || uniqueApps.containsKey(pkg)) continue
                val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                val icon = try {
                    info.loadIcon(pm)
                } catch (_: Exception) {
                    null
                }
                uniqueApps[pkg] = AppEntry(
                    packageName = pkg,
                    label = label,
                    icon = icon
                )
            }

            val blockedSet = prefs.getBlockedPackages()
            val sorted = uniqueApps.values.sortedWith(
                compareByDescending<AppEntry> { blockedSet.contains(it.packageName) }
                    .thenBy { it.label.lowercase() }
            )

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allInstalledApps = sorted
                progressBar.visibility = View.GONE
                filterApps()
                updateSelectedCount()
            }
        }
    }

    private fun filterApps() {
        val blockedSet = prefs.getBlockedPackages()
        val filtered = allInstalledApps.filter { app ->
            val matchesBlocked = !showBlockedOnly || blockedSet.contains(app.packageName)
            val matchesQuery = currentQuery.isEmpty() ||
                app.label.contains(currentQuery, ignoreCase = true) ||
                app.packageName.contains(currentQuery, ignoreCase = true)
            matchesBlocked && matchesQuery
        }
        adapter.submitList(filtered)
        val hasItems = filtered.isNotEmpty()
        rvApps.visibility = if (hasItems) View.VISIBLE else View.GONE
        tvEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
        tvEmptyState.text = if (showBlockedOnly && currentQuery.isEmpty()) {
            getString(R.string.empty_blocked_filter)
        } else {
            getString(R.string.empty_search_result)
        }
    }

    private fun updateSelectedCount() {
        val count = prefs.getBlockedPackages().size
        tvSelectedCount.text = getString(R.string.selected_apps_count, count)
        btnClearAllApps.visibility = if (count > 0) View.VISIBLE else View.GONE
    }
}
