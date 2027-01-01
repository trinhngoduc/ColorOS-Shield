package com.coloros.shield

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

object EmergencyBreakDialogHelper {

    fun showStartDialog(
        context: Context,
        prefs: PrefsManager,
        group: AppGroup,
        onDurationChosen: (minutes: Int, config: EmergencyBreakConfig) -> Unit
    ) {
        val nowMs = System.currentTimeMillis()
        prefs.clearExpiredEmergencyBreaks(nowMs)
        val cfg = group.emergencyBreak.normalized()
        val status = prefs.getGroupEmergencyBreakEligibility(group, nowMs)
        if (!status.allowed) {
            Toast.makeText(context, status.reason, Toast.LENGTH_LONG).show()
            return
        }

        val view = LayoutInflater.from(context).inflate(R.layout.dialog_emergency_break_start, null)
        val tvGroupName = view.findViewById<TextView>(R.id.tvEmergencyStartGroupName)
        val btnClose = view.findViewById<TextView>(R.id.btnEmergencyStartClose)
        val tvSummary = view.findViewById<TextView>(R.id.tvEmergencyStartSummary)
        val chipsRow = view.findViewById<LinearLayout>(R.id.emergencyQuickChipsRow)
        val etMinutes = view.findViewById<EditText>(R.id.etEmergencyCustomMinutes)
        val tvError = view.findViewById<TextView>(R.id.tvEmergencyStartError)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnEmergencyStartCancel)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btnEmergencyStartConfirm)

        tvGroupName.text = "Chỉ tạm mở nhóm: ${group.name}"

        val remDailyText = status.remainingDailyMinutes?.let { "Còn ${it}p hôm nay" } ?: "Không giới hạn phút/ngày"
        val remCountText = status.remainingBreaksToday?.let { " · còn $it lần" } ?: ""
        val frictionText = if (cfg.requireFriction) {
            "\nSau khi bấm, bạn sẽ qua bước Khóa ma sát của nhóm trước khi bắt đầu."
        } else {
            ""
        }
        tvSummary.text = "$remDailyText$remCountText · tối đa ${status.maxGrantableMinutes}p cho lần này.$frictionText"

        val quickOptions = EmergencyBreakLogic.suggestQuickDurations(status.maxGrantableMinutes)
        val density = context.resources.displayMetrics.density
        var selectedMinutes = quickOptions.lastOrNull() ?: status.maxGrantableMinutes
        etMinutes.setText(selectedMinutes.toString())
        etMinutes.setSelection(etMinutes.text.length)

        val chipViews = mutableListOf<Pair<Int, TextView>>()
        fun styleChips() {
            for ((value, chip) in chipViews) {
                val active = value == selectedMinutes
                chip.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12f * density
                    setColor(
                        ContextCompat.getColor(
                            context,
                            if (active) R.color.status_warning else R.color.card_bg
                        )
                    )
                    setStroke(
                        (if (active) 0 else 1 * density).toInt().coerceAtLeast(if (active) 0 else 1),
                        ContextCompat.getColor(
                            context,
                            if (active) R.color.status_warning else R.color.divider_color
                        )
                    )
                }
                chip.setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (active) R.color.card_bg else R.color.text_primary
                    )
                )
            }
        }

        if (quickOptions.isEmpty()) {
            chipsRow.visibility = View.GONE
        } else {
            quickOptions.forEachIndexed { idx, mins ->
                val chip = TextView(context).apply {
                    text = "${mins}p"
                    gravity = Gravity.CENTER
                    maxLines = 1
                    includeFontPadding = false
                    textSize = 13.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    isClickable = true
                    isFocusable = true
                    val lp = LinearLayout.LayoutParams(0, (42 * density).toInt(), 1f)
                    if (idx > 0) lp.marginStart = (6 * density).toInt()
                    layoutParams = lp
                    setOnClickListener {
                        selectedMinutes = mins
                        etMinutes.setText(mins.toString())
                        etMinutes.setSelection(etMinutes.text.length)
                        tvError.visibility = View.GONE
                        styleChips()
                    }
                }
                chipViews.add(mins to chip)
                chipsRow.addView(chip)
            }
            styleChips()
        }

        etMinutes.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val parsed = s?.toString()?.trim()?.toIntOrNull()
                if (parsed != selectedMinutes) {
                    selectedMinutes = parsed ?: -1
                    styleChips()
                }
                if (tvError.visibility == View.VISIBLE) {
                    tvError.visibility = View.GONE
                }
            }
        })

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(view)
            .create()

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            val raw = etMinutes.text?.toString()?.trim()?.toIntOrNull()
            if (raw == null || raw <= 0) {
                tvError.text = context.getString(R.string.emergency_error_invalid_minutes)
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (raw > status.maxGrantableMinutes) {
                tvError.text = context.getString(
                    R.string.emergency_error_exceed_limit,
                    status.maxGrantableMinutes
                )
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            dialog.dismiss()
            onDurationChosen(raw, cfg)
        }

        dialog.show()
    }

    fun showConfigDialog(
        context: Context,
        groupName: String,
        oldCfg: EmergencyBreakConfig,
        onSaveRequested: (oldCfg: EmergencyBreakConfig, newCfg: EmergencyBreakConfig) -> Unit
    ) {
        val normalizedOld = oldCfg.normalized()
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_emergency_break_config, null)
        val tvGroupName = view.findViewById<TextView>(R.id.tvEmergencyConfigGroupName)
        val btnClose = view.findViewById<TextView>(R.id.btnEmergencyConfigClose)
        val switchEnabled = view.findViewById<MaterialSwitch>(R.id.switchEmergencyEnabled)
        val etDailyMin = view.findViewById<EditText>(R.id.etEmergencyDailyMinutes)
        val etPerBreakMin = view.findViewById<EditText>(R.id.etEmergencyPerBreakMinutes)
        val etMaxBreaks = view.findViewById<EditText>(R.id.etEmergencyMaxBreaks)
        val etCooldownMin = view.findViewById<EditText>(R.id.etEmergencyCooldownMinutes)
        val switchFriction = view.findViewById<MaterialSwitch>(R.id.switchEmergencyFriction)
        val switchAllowStrict = view.findViewById<MaterialSwitch>(R.id.switchEmergencyAllowStrict)
        val switchAllowDetox = view.findViewById<MaterialSwitch>(R.id.switchEmergencyAllowDetox)
        val tvError = view.findViewById<TextView>(R.id.tvEmergencyConfigError)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnEmergencyConfigCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnEmergencyConfigSave)

        tvGroupName.text = "Nhóm: $groupName"
        switchEnabled.isChecked = normalizedOld.enabled
        etDailyMin.setText(normalizedOld.maxDailyMinutes.toString())
        etPerBreakMin.setText(normalizedOld.maxPerBreakMinutes.toString())
        etMaxBreaks.setText(normalizedOld.maxBreaksPerDay.toString())
        etCooldownMin.setText(normalizedOld.cooldownMinutes.toString())
        switchFriction.isChecked = normalizedOld.requireFriction
        switchAllowStrict.isChecked = normalizedOld.allowDuringStrict
        switchAllowDetox.isChecked = normalizedOld.allowDuringDetox

        val clearErrorWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (tvError.visibility == View.VISIBLE) {
                    tvError.visibility = View.GONE
                }
            }
        }
        etDailyMin.addTextChangedListener(clearErrorWatcher)
        etPerBreakMin.addTextChangedListener(clearErrorWatcher)
        etMaxBreaks.addTextChangedListener(clearErrorWatcher)
        etCooldownMin.addTextChangedListener(clearErrorWatcher)

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(view)
            .create()

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            val dailyMin = etDailyMin.text?.toString()?.trim()?.toIntOrNull()
            val perBreakMin = etPerBreakMin.text?.toString()?.trim()?.toIntOrNull()
            val maxBreaks = etMaxBreaks.text?.toString()?.trim()?.toIntOrNull()
            val cooldownMin = etCooldownMin.text?.toString()?.trim()?.toIntOrNull()

            if (dailyMin == null || dailyMin < 0 || dailyMin > EmergencyBreakConfig.MAX_DAILY_MINUTES_LIMIT) {
                tvError.text = "Phút/ngày phải từ 0 đến ${EmergencyBreakConfig.MAX_DAILY_MINUTES_LIMIT} (0 = không giới hạn)."
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (perBreakMin == null || perBreakMin < 1 || perBreakMin > EmergencyBreakConfig.MAX_PER_BREAK_MINUTES_LIMIT) {
                tvError.text = "Tối đa mỗi lần phải từ 1 đến ${EmergencyBreakConfig.MAX_PER_BREAK_MINUTES_LIMIT} phút."
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (maxBreaks == null || maxBreaks < 0 || maxBreaks > EmergencyBreakConfig.MAX_BREAKS_PER_DAY_LIMIT) {
                tvError.text = "Số lần/ngày phải từ 0 đến ${EmergencyBreakConfig.MAX_BREAKS_PER_DAY_LIMIT} (0 = không giới hạn)."
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (cooldownMin == null || cooldownMin < 0 || cooldownMin > EmergencyBreakConfig.MAX_COOLDOWN_MINUTES_LIMIT) {
                tvError.text = "Chờ giữa 2 lần phải từ 0 đến ${EmergencyBreakConfig.MAX_COOLDOWN_MINUTES_LIMIT} phút."
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }

            val newCfg = EmergencyBreakConfig(
                enabled = switchEnabled.isChecked,
                maxDailyMinutes = dailyMin,
                maxPerBreakMinutes = perBreakMin,
                maxBreaksPerDay = maxBreaks,
                cooldownMinutes = cooldownMin,
                requireFriction = switchFriction.isChecked,
                allowDuringStrict = switchAllowStrict.isChecked,
                allowDuringDetox = switchAllowDetox.isChecked
            ).normalized()

            dialog.dismiss()
            onSaveRequested(normalizedOld, newCfg)
        }

        dialog.show()
    }
}
