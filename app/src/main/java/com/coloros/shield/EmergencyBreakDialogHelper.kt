package com.coloros.shield

import android.content.Context
import android.content.res.ColorStateList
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
        onDurationChosen: (minutes: Int, config: EmergencyBreakConfig) -> Unit
    ) {
        val nowMs = System.currentTimeMillis()
        prefs.clearExpiredEmergencyBreak(nowMs)
        val cfg = prefs.getEmergencyBreakConfig()
        val status = prefs.getEmergencyBreakEligibility(nowMs)
        if (!status.allowed) {
            Toast.makeText(context, status.reason, Toast.LENGTH_LONG).show()
            return
        }

        val view = LayoutInflater.from(context).inflate(R.layout.dialog_emergency_break_start, null)
        val tvSummary = view.findViewById<TextView>(R.id.tvEmergencyStartSummary)
        val tvPartialNote = view.findViewById<TextView>(R.id.tvEmergencyStartPartialNote)
        val chipsRow = view.findViewById<LinearLayout>(R.id.emergencyQuickChipsRow)
        val etMinutes = view.findViewById<EditText>(R.id.etEmergencyCustomMinutes)
        val tvError = view.findViewById<TextView>(R.id.tvEmergencyStartError)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnEmergencyStartCancel)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btnEmergencyStartConfirm)

        val remDailyText = status.remainingDailyMinutes?.let { "Còn ${it}p hôm nay" } ?: "Không giới hạn phút/ngày"
        val remCountText = status.remainingBreaksToday?.let { " · còn $it lần" } ?: ""
        val frictionText = if (cfg.requireFriction) "\nSau khi bấm, bạn sẽ qua bước Khóa ma sát trước khi bắt đầu." else ""
        tvSummary.text = "$remDailyText$remCountText · tối đa ${status.maxGrantableMinutes}p cho lần này.$frictionText"

        if (status.partialScopeNote.isNotBlank()) {
            tvPartialNote.visibility = View.VISIBLE
            tvPartialNote.text = status.partialScopeNote
        }

        val quickOptions = EmergencyBreakLogic.suggestQuickDurations(status.maxGrantableMinutes)
        val density = context.resources.displayMetrics.density
        var selectedMinutes = quickOptions.lastOrNull() ?: status.maxGrantableMinutes
        etMinutes.setText(selectedMinutes.toString())
        etMinutes.setSelection(etMinutes.text.length)

        val chipButtons = mutableListOf<Pair<Int, MaterialButton>>()
        fun styleChips() {
            for ((value, btn) in chipButtons) {
                val active = value == selectedMinutes
                btn.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        context,
                        if (active) R.color.status_warning else R.color.card_bg
                    )
                )
                btn.setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (active) R.color.card_bg else R.color.text_primary
                    )
                )
                btn.strokeColor = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        context,
                        if (active) R.color.status_warning else R.color.divider_soft
                    )
                )
            }
        }

        quickOptions.forEachIndexed { idx, mins ->
            val chip = MaterialButton(
                context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "${mins}p"
                isAllCaps = false
                textSize = 12.5f
                insetTop = 0
                insetBottom = 0
                minimumWidth = 0
                minWidth = 0
                minimumHeight = 0
                minHeight = (38 * density).toInt()
                cornerRadius = (10 * density).toInt()
                val lp = LinearLayout.LayoutParams(0, (38 * density).toInt(), 1f)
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
            chipButtons.add(mins to chip)
            chipsRow.addView(chip)
        }
        styleChips()

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(view)
            .create()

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
        prefs: PrefsManager,
        onSaveRequested: (oldCfg: EmergencyBreakConfig, newCfg: EmergencyBreakConfig) -> Unit
    ) {
        val oldCfg = prefs.getEmergencyBreakConfig()
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_emergency_break_config, null)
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

        switchEnabled.isChecked = oldCfg.enabled
        etDailyMin.setText(oldCfg.maxDailyMinutes.toString())
        etPerBreakMin.setText(oldCfg.maxPerBreakMinutes.toString())
        etMaxBreaks.setText(oldCfg.maxBreaksPerDay.toString())
        etCooldownMin.setText(oldCfg.cooldownMinutes.toString())
        switchFriction.isChecked = oldCfg.requireFriction
        switchAllowStrict.isChecked = oldCfg.allowDuringStrict
        switchAllowDetox.isChecked = oldCfg.allowDuringDetox

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(view)
            .create()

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
            onSaveRequested(oldCfg, newCfg)
        }

        dialog.show()
    }
}
