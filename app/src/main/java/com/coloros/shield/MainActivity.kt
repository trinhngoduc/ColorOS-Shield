package com.coloros.shield

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.concurrent.Executors

/**
 * Giao diện tối giản gồm:
 * - Trạng thái & nút mở nhanh 2 quyền bắt buộc (Trợ năng & Overlay)
 * - Công tắc Bật/Tắt chế độ chặn chung
 * - Ô tìm kiếm & danh sách ứng dụng đã cài để tick chọn chặn
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var adapter: AppListAdapter

    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnGrantAccessibility: MaterialButton
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var switchMasterBlock: MaterialSwitch
    private lateinit var tvMasterState: TextView
    private lateinit var tvSelectedCount: TextView
    private lateinit var etSearch: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var rvApps: RecyclerView
    private lateinit var tvEmptyState: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private var allInstalledApps: List<AppEntry> = emptyList()
    private var currentQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applySystemBarInsets(findViewById(R.id.rootContainer))

        prefs = PrefsManager.getInstance(applicationContext)
        bindViews()
        setupMasterSwitch()
        setupPermissionButtons()
        setupAppList()
        setupSearchInput()
        loadInstalledApps()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatuses()
        updateMasterStateLabel(prefs.isBlockingEnabled())
    }

    override fun onDestroy() {
        super.onDestroy()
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
        switchMasterBlock = findViewById(R.id.switchMasterBlock)
        tvMasterState = findViewById(R.id.tvMasterState)
        tvSelectedCount = findViewById(R.id.tvSelectedCount)
        etSearch = findViewById(R.id.etSearchApps)
        progressBar = findViewById(R.id.progressLoadingApps)
        rvApps = findViewById(R.id.rvApps)
        tvEmptyState = findViewById(R.id.tvEmptyState)
    }

    private fun setupMasterSwitch() {
        val enabled = prefs.isBlockingEnabled()
        switchMasterBlock.isChecked = enabled
        updateMasterStateLabel(enabled)

        switchMasterBlock.setOnCheckedChangeListener { _, isChecked ->
            prefs.setBlockingEnabled(isChecked)
            updateMasterStateLabel(isChecked)
        }
    }

    private fun updateMasterStateLabel(enabled: Boolean) {
        tvMasterState.text = if (enabled) {
            getString(R.string.master_state_on)
        } else {
            getString(R.string.master_state_off)
        }
        tvMasterState.setTextColor(
            getColor(if (enabled) R.color.status_ok else R.color.text_secondary)
        )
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
    }

    private fun refreshPermissionStatuses() {
        val accessibilityGranted = isAccessibilityServiceEnabled()
        val overlayGranted = Settings.canDrawOverlays(this)

        if (accessibilityGranted) {
            tvAccessibilityStatus.text = getString(R.string.status_granted)
            tvAccessibilityStatus.setTextColor(getColor(R.color.status_ok))
            btnGrantAccessibility.text = getString(R.string.btn_open_settings)
        } else {
            tvAccessibilityStatus.text = getString(R.string.status_missing)
            tvAccessibilityStatus.setTextColor(getColor(R.color.status_missing))
            btnGrantAccessibility.text = getString(R.string.btn_grant_permission)
        }

        if (overlayGranted) {
            tvOverlayStatus.text = getString(R.string.status_granted)
            tvOverlayStatus.setTextColor(getColor(R.color.status_ok))
            btnGrantOverlay.text = getString(R.string.btn_open_settings)
        } else {
            tvOverlayStatus.text = getString(R.string.status_missing)
            tvOverlayStatus.setTextColor(getColor(R.color.status_missing))
            btnGrantOverlay.text = getString(R.string.btn_grant_permission)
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
        val filtered = if (currentQuery.isEmpty()) {
            allInstalledApps
        } else {
            allInstalledApps.filter {
                it.label.contains(currentQuery, ignoreCase = true) ||
                    it.packageName.contains(currentQuery, ignoreCase = true)
            }
        }
        adapter.submitList(filtered)
        val hasItems = filtered.isNotEmpty()
        rvApps.visibility = if (hasItems) View.VISIBLE else View.GONE
        tvEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
    }

    private fun updateSelectedCount() {
        val count = prefs.getBlockedPackages().size
        tvSelectedCount.text = getString(R.string.selected_apps_count, count)
    }
}
