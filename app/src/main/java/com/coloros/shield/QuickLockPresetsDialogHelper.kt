package com.coloros.shield

import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Reusable dialog allowing users to configure each of the 4 quick-lock widget duration buttons
 * with any value in Minutes, Hours, or Days.
 */
object QuickLockPresetsDialogHelper {

    private enum class DurationUnit(val label: String, val multiplierMinutes: Int) {
        MINUTES("Phút", 1),
        HOURS("Giờ", 60),
        DAYS("Ngày", 1440)
    }

    fun show(context: Context, prefs: PrefsManager, onSaved: (() -> Unit)? = null) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_quick_lock_presets, null)
        val rowsContainer = view.findViewById<LinearLayout>(R.id.presetEditorRows)
        val tvPreview = view.findViewById<TextView>(R.id.tvPresetEditorPreview)
        val density = context.resources.displayMetrics.density

        val current = prefs.getQuickLockPresetsMinutes()
        val valueInputs = ArrayList<EditText>(4)
        val selectedUnits = ArrayList<DurationUnit>(4)
        val unitButtonsPerRow = ArrayList<List<TextView>>(4)

        fun computeMinutes(index: Int): Int? {
            val raw = valueInputs[index].text?.toString()?.trim()?.toIntOrNull() ?: return null
            if (raw <= 0) return null
            val mult = selectedUnits[index].multiplierMinutes
            val total = raw.toLong() * mult.toLong()
            return total.coerceIn(1L, WidgetStateBuilder.MAX_QUICK_LOCK_MINUTES.toLong()).toInt()
        }

        fun updatePreview() {
            val labels = (0 until 4).map { idx ->
                val m = computeMinutes(idx)
                if (m != null) WidgetStateBuilder.formatQuickLockChipLabel(m, isExtend = false) else "?"
            }
            tvPreview.text = context.getString(R.string.quick_lock_presets_preview, labels.joinToString("  ·  "))
        }

        fun updateUnitChips(index: Int) {
            val activeUnit = selectedUnits[index]
            DurationUnit.values().forEachIndexed { uIdx, unit ->
                val chip = unitButtonsPerRow[index][uIdx]
                val selected = unit == activeUnit
                chip.setBackgroundResource(
                    if (selected) R.drawable.bg_widget_pill_indigo else R.drawable.bg_widget_pill_slate
                )
                chip.setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (selected) android.R.color.white else R.color.text_primary
                    )
                )
            }
        }

        for (i in 0 until 4) {
            val minutes = current.getOrElse(i) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[i] }
            val (initialValue, initialUnit) = when {
                minutes % 1440 == 0 -> (minutes / 1440) to DurationUnit.DAYS
                minutes % 60 == 0 -> (minutes / 60) to DurationUnit.HOURS
                else -> minutes to DurationUnit.MINUTES
            }
            selectedUnits.add(initialUnit)

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_widget_row_surface)
                val padH = (10 * density).toInt()
                val padV = (7 * density).toInt()
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (i > 0) topMargin = (8 * density).toInt()
                }
            }

            val label = TextView(context).apply {
                text = context.getString(R.string.quick_lock_preset_slot, i + 1)
                textSize = 12.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams((54 * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            row.addView(label)

            val input = EditText(context).apply {
                setText(initialValue.toString())
                inputType = InputType.TYPE_CLASS_NUMBER
                filters = arrayOf(InputFilter.LengthFilter(4))
                gravity = Gravity.CENTER
                textSize = 13.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.accent_dark))
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.accent_primary))
                setPadding((4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
                minHeight = (40 * density).toInt()
                layoutParams = LinearLayout.LayoutParams((56 * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = (8 * density).toInt()
                }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        updatePreview()
                    }
                })
            }
            valueInputs.add(input)
            row.addView(input)

            val unitChips = ArrayList<TextView>(3)
            DurationUnit.values().forEachIndexed { uIdx, unit ->
                val chip = TextView(context).apply {
                    text = unit.label
                    textSize = 11.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    minHeight = (36 * density).toInt()
                    setPadding((9 * density).toInt(), (4 * density).toInt(), (9 * density).toInt(), (4 * density).toInt())
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (uIdx > 0) marginStart = (4 * density).toInt()
                    }
                    setOnClickListener {
                        selectedUnits[i] = unit
                        updateUnitChips(i)
                        updatePreview()
                    }
                }
                unitChips.add(chip)
                row.addView(chip)
            }
            unitButtonsPerRow.add(unitChips)
            updateUnitChips(i)
            rowsContainer.addView(row)
        }
        updatePreview()

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.quick_lock_presets_dialog_title)
            .setView(view)
            .setNeutralButton(R.string.btn_reset_defaults) { _, _ ->
                prefs.saveQuickLockPresetsMinutes(WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES)
                Toast.makeText(context, R.string.toast_quick_lock_presets_reset, Toast.LENGTH_SHORT).show()
                onSaved?.invoke()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save_short, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = mutableListOf<Int>()
                for (i in 0 until 4) {
                    val mins = computeMinutes(i)
                    if (mins == null) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_quick_lock_preset_invalid, i + 1),
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }
                    parsed.add(mins)
                }
                prefs.saveQuickLockPresetsMinutes(parsed)
                Toast.makeText(context, R.string.toast_quick_lock_presets_saved, Toast.LENGTH_SHORT).show()
                onSaved?.invoke()
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
