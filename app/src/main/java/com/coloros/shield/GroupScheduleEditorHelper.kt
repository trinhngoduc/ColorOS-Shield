package com.coloros.shield

import android.app.TimePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.Calendar

/**
 * Hỗ trợ hiển thị và tương tác trực quan cho thẻ "Lịch trình trong tuần":
 * - Timeline 24h hôm nay (Tự do / Nhắc nhở / Khóa cứng)
 * - Chọn chế độ mặc định ngoài khung giờ (cho phép "cấm cả ngày, chỉ nghỉ một khoảng")
 * - Mẫu lịch nhanh 1 chạm
 * - Từng khung giờ hỗ trợ Bật/Tắt, Tên gợi nhớ, 3 hành động, 7 ngày vừa 1 dòng & chọn nhanh ngày
 */
object GroupScheduleEditorHelper {

    private val WEEKDAYS = setOf(
        Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY
    )
    private val WEEKEND = setOf(Calendar.SATURDAY, Calendar.SUNDAY)

    fun styleThreeWayButtons(
        context: Context,
        btnAllow: MaterialButton,
        btnMindful: MaterialButton,
        btnStrict: MaterialButton,
        selected: WindowAction
    ) {
        val neutralBg = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.card_bg))
        val neutralStroke = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.divider_soft))
        val neutralText = ContextCompat.getColor(context, R.color.text_secondary)

        fun apply(btn: MaterialButton, active: Boolean, activeColorHex: String) {
            if (active) {
                val c = Color.parseColor(activeColorHex)
                btn.backgroundTintList = ColorStateList.valueOf(c)
                btn.strokeColor = ColorStateList.valueOf(c)
                btn.setTextColor(Color.WHITE)
            } else {
                btn.backgroundTintList = neutralBg
                btn.strokeColor = neutralStroke
                btn.setTextColor(neutralText)
            }
        }

        apply(btnAllow, selected == WindowAction.ALLOW, "#059669")
        apply(btnMindful, selected == WindowAction.MINDFUL, "#4F46E5")
        apply(btnStrict, selected == WindowAction.STRICT, "#E11D48")
    }

    fun refreshTimeline(
        scheduleEnabled: Boolean,
        outsideAction: WindowAction,
        baseMode: BlockMode,
        windows: List<ScheduleWindow>,
        timelineView: ScheduleTimelineView,
        summaryTv: TextView
    ) {
        val tempConfig = ScheduleConfig(
            enabled = scheduleEnabled,
            strictDuringSchedule = windows.any { it.enabled && it.action == WindowAction.STRICT },
            startHour = windows.firstOrNull()?.startHour ?: 8,
            startMinute = windows.firstOrNull()?.startMinute ?: 0,
            endHour = windows.firstOrNull()?.endHour ?: 22,
            endMinute = windows.firstOrNull()?.endMinute ?: 0,
            activeDays = windows.firstOrNull()?.activeDays ?: PrefsManager.DEFAULT_ACTIVE_DAYS,
            windows = windows,
            outsideAction = outsideAction
        )
        val nowCal = Calendar.getInstance()
        val dayActions = ScheduleHelper.computeDayTimeline(tempConfig, baseMode, nowCal.get(Calendar.DAY_OF_WEEK))
        val nowAction = ScheduleHelper.resolveActionAt(tempConfig, baseMode, nowCal)
        timelineView.setDayActions(dayActions)
        summaryTv.text = ScheduleHelper.summarizeDayTimeline(dayActions, nowAction)
    }

    fun outsideActionHint(action: WindowAction): String {
        return when (action) {
            WindowAction.ALLOW -> "Bình thường mở tự do — chỉ chặn vào các khung giờ đặt bên dưới."
            WindowAction.MINDFUL -> "Bình thường nhắc nhở theo Quy tắc phía trên; đến khung giờ thì áp dụng mức riêng."
            WindowAction.STRICT -> "Cả ngày bị khóa cứng — chỉ cho mở hoặc nghỉ vào các khung giờ bạn cho phép bên dưới."
        }
    }

    fun renderWindows(
        context: Context,
        container: LinearLayout,
        editWindows: MutableList<ScheduleWindow>,
        onChanged: () -> Unit
    ) {
        container.removeAllViews()
        val inflater = LayoutInflater.from(context)
        val overlappingIds = ScheduleHelper.detectOverlappingWindowIds(editWindows)

        editWindows.forEachIndexed { _, initialWin ->
            val winId = initialWin.id
            val winView = inflater.inflate(R.layout.item_schedule_window, container, false)
            val cardRoot = winView.findViewById<View>(R.id.cardWindowRoot)
            val tvTitle = winView.findViewById<TextView>(R.id.tvWindowTitle)
            val tvDuration = winView.findViewById<TextView>(R.id.tvWindowDuration)
            val swEnabled = winView.findViewById<MaterialSwitch>(R.id.switchWindowEnabled)
            val btnRemove = winView.findViewById<MaterialButton>(R.id.btnRemoveWindow)
            val etLabel = winView.findViewById<EditText>(R.id.etWindowLabel)
            val btnStart = winView.findViewById<MaterialButton>(R.id.btnWindowStart)
            val btnEnd = winView.findViewById<MaterialButton>(R.id.btnWindowEnd)
            val btnAllow = winView.findViewById<MaterialButton>(R.id.btnWinActionAllow)
            val btnMindful = winView.findViewById<MaterialButton>(R.id.btnWinActionMindful)
            val btnStrict = winView.findViewById<MaterialButton>(R.id.btnWinActionStrict)
            val tvOverlap = winView.findViewById<TextView>(R.id.tvWindowOverlapHint)
            val btnAllDays = winView.findViewById<TextView>(R.id.btnDaysPresetAll)
            val btnWeekdays = winView.findViewById<TextView>(R.id.btnDaysPresetWeekdays)
            val btnWeekend = winView.findViewById<TextView>(R.id.btnDaysPresetWeekend)

            val dayChecks = mapOf(
                Calendar.MONDAY to winView.findViewById<CheckBox>(R.id.cbWinMon),
                Calendar.TUESDAY to winView.findViewById<CheckBox>(R.id.cbWinTue),
                Calendar.WEDNESDAY to winView.findViewById<CheckBox>(R.id.cbWinWed),
                Calendar.THURSDAY to winView.findViewById<CheckBox>(R.id.cbWinThu),
                Calendar.FRIDAY to winView.findViewById<CheckBox>(R.id.cbWinFri),
                Calendar.SATURDAY to winView.findViewById<CheckBox>(R.id.cbWinSat),
                Calendar.SUNDAY to winView.findViewById<CheckBox>(R.id.cbWinSun)
            )

            fun currentIndex(): Int = editWindows.indexOfFirst { it.id == winId }

            fun refreshRowUi() {
                val idx = currentIndex()
                if (idx < 0) return
                val cur = editWindows[idx]
                tvTitle.text = "Khung ${idx + 1}"
                val durMin = ScheduleHelper.windowDurationMinutes(cur)
                val overnight = (cur.endHour * 60 + cur.endMinute) < (cur.startHour * 60 + cur.startMinute)
                val durText = ScheduleHelper.formatDurationHoursMinutes(durMin)
                tvDuration.text = if (overnight) "· $durText (qua đêm)" else "· $durText"
                btnStart.text = ScheduleHelper.formatTime(cur.startHour, cur.startMinute)
                btnEnd.text = ScheduleHelper.formatTime(cur.endHour, cur.endMinute)
                styleThreeWayButtons(context, btnAllow, btnMindful, btnStrict, cur.action)
                cardRoot.alpha = if (cur.enabled) 1f else 0.58f
                tvOverlap.visibility = if (cur.enabled && overlappingIds.contains(cur.id)) View.VISIBLE else View.GONE
            }

            swEnabled.isChecked = initialWin.enabled
            btnRemove.visibility = if (editWindows.size > 1) View.VISIBLE else View.GONE
            etLabel.setText(initialWin.label)
            refreshRowUi()

            etLabel.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val idx = currentIndex()
                    if (idx >= 0) {
                        editWindows[idx] = editWindows[idx].copy(label = s?.toString().orEmpty().take(32))
                    }
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })

            swEnabled.setOnCheckedChangeListener { _, isChecked ->
                val idx = currentIndex()
                if (idx >= 0) {
                    editWindows[idx] = editWindows[idx].copy(enabled = isChecked)
                    refreshRowUi()
                    onChanged()
                }
            }

            btnRemove.setOnClickListener {
                editWindows.removeAll { it.id == winId }
                renderWindows(context, container, editWindows, onChanged)
                onChanged()
            }

            btnStart.setOnClickListener {
                val idx = currentIndex()
                if (idx < 0) return@setOnClickListener
                val cur = editWindows[idx]
                TimePickerDialog(context, { _, h, m ->
                    val upd = currentIndex()
                    if (upd >= 0) {
                        editWindows[upd] = editWindows[upd].copy(startHour = h, startMinute = m)
                        renderWindows(context, container, editWindows, onChanged)
                        onChanged()
                    }
                }, cur.startHour, cur.startMinute, true).show()
            }

            btnEnd.setOnClickListener {
                val idx = currentIndex()
                if (idx < 0) return@setOnClickListener
                val cur = editWindows[idx]
                TimePickerDialog(context, { _, h, m ->
                    val upd = currentIndex()
                    if (upd >= 0) {
                        editWindows[upd] = editWindows[upd].copy(endHour = h, endMinute = m)
                        renderWindows(context, container, editWindows, onChanged)
                        onChanged()
                    }
                }, cur.endHour, cur.endMinute, true).show()
            }

            fun setAction(next: WindowAction) {
                val idx = currentIndex()
                if (idx >= 0) {
                    editWindows[idx] = editWindows[idx].copy(
                        action = next,
                        strictDuringWindow = next == WindowAction.STRICT
                    )
                    refreshRowUi()
                    onChanged()
                }
            }

            btnAllow.setOnClickListener { setAction(WindowAction.ALLOW) }
            btnMindful.setOnClickListener { setAction(WindowAction.MINDFUL) }
            btnStrict.setOnClickListener { setAction(WindowAction.STRICT) }

            for ((day, cb) in dayChecks) {
                cb.isChecked = initialWin.activeDays.contains(day)
                cb.setOnCheckedChangeListener { _, isChecked ->
                    val idx = currentIndex()
                    if (idx >= 0) {
                        val nextDays = editWindows[idx].activeDays.toMutableSet()
                        if (isChecked) nextDays.add(day) else nextDays.remove(day)
                        editWindows[idx] = editWindows[idx].copy(activeDays = nextDays)
                        onChanged()
                    }
                }
            }

            fun applyDaysPreset(days: Set<Int>) {
                val idx = currentIndex()
                if (idx >= 0) {
                    editWindows[idx] = editWindows[idx].copy(activeDays = days)
                    renderWindows(context, container, editWindows, onChanged)
                    onChanged()
                }
            }

            btnAllDays.setOnClickListener { applyDaysPreset(PrefsManager.DEFAULT_ACTIVE_DAYS) }
            btnWeekdays.setOnClickListener { applyDaysPreset(WEEKDAYS) }
            btnWeekend.setOnClickListener { applyDaysPreset(WEEKEND) }

            container.addView(winView)
        }
    }
}
