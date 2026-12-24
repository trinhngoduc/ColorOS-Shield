package com.coloros.shield

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Polished dialog allowing users to configure the 2 quick-lock widget duration buttons
 * with any value in Minutes, Hours, or Days without wrapping, clipping, or double dialogs.
 */
object QuickLockPresetsDialogHelper {

    private enum class DurationUnit(val label: String, val multiplierMinutes: Int) {
        MINUTES("Phút", 1),
        HOURS("Giờ", 60),
        DAYS("Ngày", 1440)
    }

    fun show(
        context: Context,
        prefs: PrefsManager,
        onSaved: (() -> Unit)? = null,
        onDismiss: (() -> Unit)? = null
    ) {
        val count = WidgetStateBuilder.QUICK_LOCK_PRESET_COUNT
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_quick_lock_presets, null)
        val rowsContainer = view.findViewById<LinearLayout>(R.id.presetEditorRows)
        val tvError = view.findViewById<TextView>(R.id.tvPresetEditorError)
        val previewChips = listOf(
            view.findViewById<TextView>(R.id.tvPresetPreviewChip1),
            view.findViewById<TextView>(R.id.tvPresetPreviewChip2)
        )
        val btnClose = view.findViewById<View>(R.id.btnPresetEditorClose)
        val btnReset = view.findViewById<MaterialButton>(R.id.btnPresetEditorReset)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btnPresetEditorCancel)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnPresetEditorSave)
        val density = context.resources.displayMetrics.density

        val current = prefs.getQuickLockPresetsMinutes()
        val valueInputs = ArrayList<EditText>(count)
        val selectedUnits = ArrayList<DurationUnit>(count)
        val unitButtonsPerRow = ArrayList<List<TextView>>(count)
        val slotBadges = ArrayList<TextView>(count)

        fun computeMinutes(index: Int): Int? {
            val raw = valueInputs[index].text?.toString()?.trim()?.toIntOrNull() ?: return null
            if (raw <= 0) return null
            val mult = selectedUnits[index].multiplierMinutes
            val total = raw.toLong() * mult.toLong()
            return total.coerceIn(1L, WidgetStateBuilder.MAX_QUICK_LOCK_MINUTES.toLong()).toInt()
        }

        fun updatePreview() {
            tvError.visibility = View.GONE
            for (idx in 0 until count) {
                val mins = computeMinutes(idx)
                val chipLabel = if (mins != null) {
                    WidgetStateBuilder.formatQuickLockChipLabel(mins, isExtend = false)
                } else {
                    "?"
                }
                val fullLabel = if (mins != null) {
                    WidgetStateBuilder.formatQuickLockButtonTitle(mins)
                } else {
                    "Chưa hợp lệ"
                }
                previewChips.getOrNull(idx)?.text = chipLabel
                slotBadges.getOrNull(idx)?.text = fullLabel
            }
        }

        fun updateUnitChips(index: Int) {
            val activeUnit = selectedUnits[index]
            DurationUnit.values().forEachIndexed { uIdx, unit ->
                val chip = unitButtonsPerRow[index][uIdx]
                val selected = unit == activeUnit
                if (selected) {
                    chip.setBackgroundResource(R.drawable.bg_segmented_active)
                    chip.setTextColor(ContextCompat.getColor(context, android.R.color.white))
                } else {
                    chip.background = null
                    chip.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                }
            }
        }

        fun splitMinutes(minutes: Int): Pair<Int, DurationUnit> = when {
            minutes % 1440 == 0 -> (minutes / 1440) to DurationUnit.DAYS
            minutes % 60 == 0 -> (minutes / 60) to DurationUnit.HOURS
            else -> minutes to DurationUnit.MINUTES
        }

        for (i in 0 until count) {
            val minutes = current.getOrElse(i) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[i] }
            val (initialValue, initialUnit) = splitMinutes(minutes)
            selectedUnits.add(initialUnit)

            // 2-row card so number box and Phút/Giờ/Ngày segmented tabs always stay on 1 clean line
            val isHorizontal = rowsContainer.orientation == LinearLayout.HORIZONTAL
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_widget_row_surface)
                val pad = (12 * density).toInt()
                setPadding(pad, pad, pad, pad)
                layoutParams = if (isHorizontal) {
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply {
                        if (i > 0) marginStart = (10 * density).toInt()
                    }
                } else {
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (i > 0) topMargin = (10 * density).toInt()
                    }
                }
            }

            // Row 1: Slot title + human-readable live summary (e.g., "1 giờ", "1g 30p", "2 ngày")
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val label = TextView(context).apply {
                text = context.getString(R.string.quick_lock_preset_slot, i + 1)
                textSize = 13.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val badge = TextView(context).apply {
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.accent_dark))
                setBackgroundResource(R.drawable.bg_widget_pill_soft)
                includeFontPadding = false
                setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            }
            slotBadges.add(badge)
            headerRow.addView(label)
            headerRow.addView(badge)
            card.addView(headerRow)

            // Row 2: Rounded number input + spacious segmented unit picker
            val controlsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (46 * density).toInt()
                ).apply {
                    topMargin = (10 * density).toInt()
                }
            }

            val input = EditText(context).apply {
                setText(initialValue.toString())
                inputType = InputType.TYPE_CLASS_NUMBER
                filters = arrayOf(InputFilter.LengthFilter(4))
                gravity = Gravity.CENTER
                textSize = 16.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setBackgroundResource(R.drawable.bg_input_surface)
                backgroundTintList = null
                isSingleLine = true
                setSelectAllOnFocus(true)
                hint = "0"
                setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding((6 * density).toInt(), 0, (6 * density).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(
                    (66 * density).toInt(),
                    LinearLayout.LayoutParams.MATCH_PARENT
                ).apply {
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
            controlsRow.addView(input)

            val segmentedTrack = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_segmented_track)
                val padTrack = (3 * density).toInt()
                setPadding(padTrack, padTrack, padTrack, padTrack)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1f
                )
            }

            val unitChips = ArrayList<TextView>(3)
            DurationUnit.values().forEachIndexed { _, unit ->
                val chip = TextView(context).apply {
                    text = unit.label
                    textSize = 12f
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    isSingleLine = true
                    maxLines = 1
                    setPadding((2 * density).toInt(), 0, (2 * density).toInt(), 0)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1f
                    )
                    setOnClickListener {
                        selectedUnits[i] = unit
                        updateUnitChips(i)
                        updatePreview()
                    }
                }
                unitChips.add(chip)
                segmentedTrack.addView(chip)
            }
            unitButtonsPerRow.add(unitChips)
            updateUnitChips(i)
            controlsRow.addView(segmentedTrack)
            card.addView(controlsRow)
            rowsContainer.addView(card)
        }
        updatePreview()

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(view)
            .create()

        dialog.setOnDismissListener { onDismiss?.invoke() }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnReset.setOnClickListener {
            // Reset inputs in-place so user sees defaults immediately and chooses when to save
            WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES.forEachIndexed { idx, defaultMins ->
                val (v, unit) = splitMinutes(defaultMins)
                selectedUnits[idx] = unit
                valueInputs[idx].setText(v.toString())
                updateUnitChips(idx)
            }
            updatePreview()
        }
        btnSave.setOnClickListener {
            val parsed = mutableListOf<Int>()
            for (i in 0 until count) {
                val mins = computeMinutes(i)
                if (mins == null) {
                    val msg = context.getString(R.string.toast_quick_lock_preset_invalid, i + 1)
                    tvError.text = msg
                    tvError.visibility = View.VISIBLE
                    valueInputs[i].requestFocus()
                    return@setOnClickListener
                }
                parsed.add(mins)
            }
            prefs.saveQuickLockPresetsMinutes(parsed)
            Toast.makeText(context, R.string.toast_quick_lock_presets_saved, Toast.LENGTH_SHORT).show()
            onSaved?.invoke()
            dialog.dismiss()
        }

        dialog.show()
        val dm = context.resources.displayMetrics
        val isLandscape = dm.widthPixels > dm.heightPixels
        val maxW = if (isLandscape) (660 * density).toInt() else (420 * density).toInt()
        val targetWidth = (dm.widthPixels - (28 * density).toInt()).coerceAtMost(maxW)
        dialog.window?.setLayout(targetWidth, WindowManager.LayoutParams.WRAP_CONTENT)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
}
