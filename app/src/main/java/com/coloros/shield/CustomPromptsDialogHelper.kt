package com.coloros.shield

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Hộp thoại cho phép người dùng tự thêm/sửa câu nhắc tỉnh thức và câu cam kết gõ không dấu.
 */
object CustomPromptsDialogHelper {

    fun show(context: Context, prefs: PrefsManager) {
        val density = context.resources.displayMetrics.density
        val padH = (20 * density).toInt()
        val padV = (10 * density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
        }

        val tvPromptsLabel = TextView(context).apply {
            text = context.getString(R.string.custom_prompts_label)
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(context.getColor(R.color.text_primary))
        }

        val etPrompts = EditText(context).apply {
            background = context.getDrawable(R.drawable.bg_input_surface)
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            textSize = 13f
            setTextColor(context.getColor(R.color.text_primary))
            setHintTextColor(context.getColor(R.color.text_secondary))
            hint = context.getString(R.string.custom_prompts_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            maxLines = 8
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setText(prefs.getCustomMindfulPrompts().joinToString("\n"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * density).toInt() }
        }

        val tvPhrasesLabel = TextView(context).apply {
            text = context.getString(R.string.custom_phrases_label)
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(context.getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (14 * density).toInt() }
        }

        val etPhrases = EditText(context).apply {
            background = context.getDrawable(R.drawable.bg_input_surface)
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            textSize = 13f
            setTextColor(context.getColor(R.color.text_primary))
            setHintTextColor(context.getColor(R.color.text_secondary))
            hint = context.getString(R.string.custom_phrases_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            maxLines = 8
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setText(prefs.getCustomPhrases().joinToString("\n"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * density).toInt() }
        }

        container.addView(tvPromptsLabel)
        container.addView(etPrompts)
        container.addView(tvPhrasesLabel)
        container.addView(etPhrases)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(container)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.custom_prompts_dialog_title)
            .setView(scroll)
            .setNeutralButton(R.string.btn_reset_defaults) { _, _ ->
                prefs.saveCustomMindfulPrompts(emptyList())
                prefs.saveCustomPhrases(emptyList())
                Toast.makeText(context, R.string.toast_custom_prompts_reset, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save_short) { _, _ ->
                val prompts = etPrompts.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
                val phrases = etPhrases.text.toString().lines().map { it.trim() }.filter { it.length >= 8 }
                prefs.saveCustomMindfulPrompts(prompts)
                prefs.saveCustomPhrases(phrases)
                Toast.makeText(context, R.string.toast_custom_prompts_saved, Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}
