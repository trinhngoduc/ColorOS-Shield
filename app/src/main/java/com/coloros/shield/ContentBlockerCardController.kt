package com.coloros.shield

import android.app.TimePickerDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import java.util.Calendar

/**
 * Điều khiển thẻ "Chặn nội dung ngắn & Web" trong tab Bảo vệ.
 * Tách riêng khỏi MainActivity để giữ mã gọn gàng, dễ bảo trì.
 */
class ContentBlockerCardController(
    private val context: Context,
    private val prefs: PrefsManager,
    private val onRequestFriction: (
        title: String,
        subtitle: String,
        frictionConfig: GroupFrictionConfig,
        onApproved: (reason: String) -> Unit
    ) -> Unit,
    private val onHistoryChanged: () -> Unit = {}
) {
    private var rootView: View? = null
    private var tvStatusBadge: TextView? = null
    private var tvA11yWarning: TextView? = null
    private var toggleAction: MaterialButtonToggleGroup? = null
    private var switchYtShorts: MaterialSwitch? = null
    private var switchFbReels: MaterialSwitch? = null
    private var switchIgReels: MaterialSwitch? = null
    private var switchZaloVideo: MaterialSwitch? = null
    private var switchShopeeVideo: MaterialSwitch? = null
    private var switchWebFb: MaterialSwitch? = null
    private var switchWebIg: MaterialSwitch? = null
    private var switchWebTiktok: MaterialSwitch? = null
    private var switchWebYtShorts: MaterialSwitch? = null
    private var etCustomDomain: TextInputEditText? = null
    private var btnAddDomain: MaterialButton? = null
    private var chipGroupDomains: ChipGroup? = null
    private var tvDomainsEmpty: TextView? = null
    private var switchFriction: MaterialSwitch? = null
    private var layoutFrictionLevel: View? = null
    private var toggleFrictionLevel: MaterialButtonToggleGroup? = null
    private var tvFrictionSummary: TextView? = null
    private var switchSchedule: MaterialSwitch? = null
    private var layoutSchedule: View? = null
    private var tvScheduleStatus: TextView? = null
    private var containerScheduleWindows: LinearLayout? = null
    private var btnAddScheduleWindow: MaterialButton? = null

    private var bindingSilently = false

    fun bind(container: View) {
        rootView = container
        tvStatusBadge = container.findViewById(R.id.tvContentBlockStatusBadge)
        tvA11yWarning = container.findViewById(R.id.tvContentBlockA11yWarning)
        toggleAction = container.findViewById(R.id.toggleContentBlockAction)
        switchYtShorts = container.findViewById(R.id.switchBlockYoutubeShorts)
        switchFbReels = container.findViewById(R.id.switchBlockFacebookReels)
        switchIgReels = container.findViewById(R.id.switchBlockInstagramReels)
        switchZaloVideo = container.findViewById(R.id.switchBlockZaloVideo)
        switchShopeeVideo = container.findViewById(R.id.switchBlockShopeeVideo)
        switchWebFb = container.findViewById(R.id.switchBlockWebFacebook)
        switchWebIg = container.findViewById(R.id.switchBlockWebInstagram)
        switchWebTiktok = container.findViewById(R.id.switchBlockWebTiktok)
        switchWebYtShorts = container.findViewById(R.id.switchBlockWebYoutubeShorts)
        etCustomDomain = container.findViewById(R.id.etCustomBlockedDomain)
        btnAddDomain = container.findViewById(R.id.btnAddCustomBlockedDomain)
        chipGroupDomains = container.findViewById(R.id.chipGroupCustomDomains)
        tvDomainsEmpty = container.findViewById(R.id.tvCustomDomainsEmpty)
        switchFriction = container.findViewById(R.id.switchContentBlockFriction)
        layoutFrictionLevel = container.findViewById(R.id.layoutContentBlockFrictionLevel)
        toggleFrictionLevel = container.findViewById(R.id.toggleContentBlockFrictionLevel)
        tvFrictionSummary = container.findViewById(R.id.tvContentBlockFrictionSummary)
        switchSchedule = container.findViewById(R.id.switchContentBlockSchedule)
        layoutSchedule = container.findViewById(R.id.layoutContentBlockSchedule)
        tvScheduleStatus = container.findViewById(R.id.tvContentBlockScheduleStatus)
        containerScheduleWindows = container.findViewById(R.id.containerContentBlockScheduleWindows)
        btnAddScheduleWindow = container.findViewById(R.id.btnAddContentScheduleWindow)

        toggleAction?.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (bindingSilently || !isChecked) return@addOnButtonCheckedListener
            val action = if (checkedId == R.id.btnContentActionOverlay) {
                ContentBlockAction.OVERLAY
            } else {
                ContentBlockAction.BACK
            }
            updateConfig { it.copy(action = action) }
        }

        bindGuardedSwitch(switchYtShorts, R.string.content_block_yt_shorts_title) { cfg, checked ->
            cfg.copy(blockYoutubeShorts = checked)
        }
        bindGuardedSwitch(switchFbReels, R.string.content_block_fb_reels_title) { cfg, checked ->
            cfg.copy(blockFacebookReels = checked)
        }
        bindGuardedSwitch(switchIgReels, R.string.content_block_ig_reels_title) { cfg, checked ->
            cfg.copy(blockInstagramReels = checked)
        }
        bindGuardedSwitch(switchZaloVideo, R.string.content_block_zalo_video_title) { cfg, checked ->
            cfg.copy(blockZaloVideo = checked)
        }
        bindGuardedSwitch(switchShopeeVideo, R.string.content_block_shopee_video_title) { cfg, checked ->
            cfg.copy(blockShopeeVideo = checked)
        }
        bindGuardedSwitch(switchWebFb, R.string.content_block_web_fb_title) { cfg, checked ->
            cfg.copy(blockWebFacebook = checked)
        }
        bindGuardedSwitch(switchWebIg, R.string.content_block_web_ig_title) { cfg, checked ->
            cfg.copy(blockWebInstagram = checked)
        }
        bindGuardedSwitch(switchWebTiktok, R.string.content_block_web_tiktok_title) { cfg, checked ->
            cfg.copy(blockWebTiktok = checked)
        }
        bindGuardedSwitch(switchWebYtShorts, R.string.content_block_web_yt_shorts_title) { cfg, checked ->
            cfg.copy(blockWebYoutubeShorts = checked)
        }

        switchFriction?.setOnCheckedChangeListener { view, checked ->
            if (bindingSilently) return@setOnCheckedChangeListener
            val current = prefs.getContentBlockConfig()
            if (checked || !current.disableFrictionEnabled) {
                updateConfig { it.copy(disableFrictionEnabled = checked) }
                return@setOnCheckedChangeListener
            }
            // Giữ nguyên trạng thái bật cho tới khi vượt qua cổng ma sát.
            setSwitchSilently(view as? MaterialSwitch, true)
            onRequestFriction(
                context.getString(R.string.content_block_friction_dialog_disable_friction_title),
                context.getString(R.string.content_block_friction_dialog_disable_friction_subtitle),
                current.effectiveFrictionConfig()
            ) { reason ->
                updateConfig { it.copy(disableFrictionEnabled = false) }
                recordFrictionLog("Tắt khóa ma sát chặn nội dung ngắn & Web", reason)
                Toast.makeText(context, R.string.content_block_friction_toast_friction_off, Toast.LENGTH_SHORT).show()
            }
        }

        toggleFrictionLevel?.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (bindingSilently || !isChecked) return@addOnButtonCheckedListener
            val nextLevel = buttonIdToFrictionLevel(checkedId)
            val current = prefs.getContentBlockConfig()
            if (nextLevel == current.disableFrictionLevel) return@addOnButtonCheckedListener
            if (!current.needsFrictionToLowerLevel(nextLevel)) {
                updateConfig { it.copy(disableFrictionLevel = nextLevel) }
                Toast.makeText(
                    context,
                    context.getString(R.string.content_block_friction_toast_level_updated, frictionLevelShortLabel(nextLevel)),
                    Toast.LENGTH_SHORT
                ).show()
                return@addOnButtonCheckedListener
            }
            // Chặn hạ độ khó trực tiếp: trả nút chọn về mức cũ trước khi hỏi ma sát.
            checkFrictionButtonSilently(current.disableFrictionLevel)
            onRequestFriction(
                context.getString(R.string.content_block_friction_dialog_lower_title),
                context.getString(R.string.content_block_friction_dialog_lower_subtitle, frictionLevelShortLabel(nextLevel)),
                current.effectiveFrictionConfig()
            ) { reason ->
                updateConfig { it.copy(disableFrictionLevel = nextLevel) }
                recordFrictionLog("Hạ ma sát chặn nội dung xuống ${frictionLevelShortLabel(nextLevel)}", reason)
                Toast.makeText(
                    context,
                    context.getString(R.string.content_block_friction_toast_level_updated, frictionLevelShortLabel(nextLevel)),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        switchSchedule?.setOnCheckedChangeListener { view, checked ->
            if (bindingSilently) return@setOnCheckedChangeListener
            val current = prefs.getContentBlockConfig()
            val ensuredWindows = if (checked && current.scheduleWindows.isEmpty()) {
                listOf(ContentBlocker.defaultScheduleWindow("cw_default"))
            } else {
                current.scheduleWindows
            }
            if (!checked || !current.needsFrictionForScheduleWeakening()) {
                updateConfig { it.copy(scheduleEnabled = checked, scheduleWindows = ensuredWindows) }
                Toast.makeText(
                    context,
                    if (checked) R.string.content_block_schedule_toast_enabled
                    else R.string.content_block_schedule_toast_disabled,
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnCheckedChangeListener
            }
            // Bật lịch giới hạn giờ chặn (tức là sẽ có giờ tự do) -> cần qua cổng ma sát.
            setSwitchSilently(view as? MaterialSwitch, false)
            onRequestFriction(
                context.getString(R.string.content_block_schedule_dialog_enable_title),
                context.getString(R.string.content_block_schedule_dialog_enable_subtitle),
                current.effectiveFrictionConfig()
            ) { reason ->
                updateConfig { it.copy(scheduleEnabled = true, scheduleWindows = ensuredWindows) }
                recordFrictionLog("Bật lịch giới hạn giờ chặn nội dung ngắn & Web", reason)
                Toast.makeText(context, R.string.content_block_schedule_toast_enabled, Toast.LENGTH_SHORT).show()
            }
        }

        btnAddScheduleWindow?.setOnClickListener {
            val current = prefs.getContentBlockConfig()
            if (current.scheduleWindows.size >= ContentBlocker.MAX_SCHEDULE_WINDOWS) {
                Toast.makeText(context, R.string.content_block_schedule_toast_limit, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val newWin = ContentBlocker.defaultScheduleWindow("cw_${System.currentTimeMillis()}")
            updateConfig { it.copy(scheduleWindows = it.scheduleWindows + newWin) }
        }

        btnAddDomain?.setOnClickListener { addCustomDomainFromInput() }
        etCustomDomain?.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addCustomDomainFromInput()
                true
            } else {
                false
            }
        }

        refresh()
    }

    fun refresh() {
        if (rootView == null) return
        val config = prefs.getContentBlockConfig()
        val a11yReady = AppBlockerService.isServiceConnected

        bindingSilently = true
        try {
            val targetActionId = if (config.action == ContentBlockAction.OVERLAY) {
                R.id.btnContentActionOverlay
            } else {
                R.id.btnContentActionBack
            }
            if (toggleAction?.checkedButtonId != targetActionId) {
                toggleAction?.check(targetActionId)
            }
            switchYtShorts?.isChecked = config.blockYoutubeShorts
            switchFbReels?.isChecked = config.blockFacebookReels
            switchIgReels?.isChecked = config.blockInstagramReels
            switchZaloVideo?.isChecked = config.blockZaloVideo
            switchShopeeVideo?.isChecked = config.blockShopeeVideo
            switchWebFb?.isChecked = config.blockWebFacebook
            switchWebIg?.isChecked = config.blockWebInstagram
            switchWebTiktok?.isChecked = config.blockWebTiktok
            switchWebYtShorts?.isChecked = config.blockWebYoutubeShorts
            switchFriction?.isChecked = config.disableFrictionEnabled
            switchSchedule?.isChecked = config.scheduleEnabled
            val targetFrictionBtnId = frictionLevelToButtonId(config.disableFrictionLevel)
            if (toggleFrictionLevel?.checkedButtonId != targetFrictionBtnId) {
                toggleFrictionLevel?.check(targetFrictionBtnId)
            }
        } finally {
            bindingSilently = false
        }

        layoutSchedule?.visibility = if (config.scheduleEnabled) View.VISIBLE else View.GONE
        if (config.scheduleEnabled) {
            val activeWin = config.activeScheduleWindow()
            tvScheduleStatus?.apply {
                when {
                    config.scheduleWindows.isEmpty() -> {
                        setText(R.string.content_block_schedule_empty_windows)
                        setTextColor(context.getColor(R.color.status_warning))
                    }
                    activeWin != null -> {
                        text = context.getString(
                            R.string.content_block_schedule_active_now,
                            ScheduleHelper.formatWindowRange(activeWin)
                        )
                        setTextColor(context.getColor(R.color.accent_primary))
                    }
                    else -> {
                        setText(R.string.content_block_schedule_inactive_now)
                        setTextColor(context.getColor(R.color.text_secondary))
                    }
                }
            }
            renderScheduleWindows(config.scheduleWindows)
        } else {
            containerScheduleWindows?.removeAllViews()
        }

        layoutFrictionLevel?.visibility = if (config.disableFrictionEnabled) View.VISIBLE else View.GONE
        tvFrictionSummary?.text = FrictionLogic.summarizeFriction(config.effectiveFrictionConfig())

        val anyEnabled = config.hasAnyEnabled()
        val inSchedule = config.isScheduleActiveNow()
        tvStatusBadge?.apply {
            when {
                anyEnabled && a11yReady && !inSchedule -> {
                    setText(R.string.content_block_badge_outside_schedule)
                    setTextColor(context.getColor(R.color.text_secondary))
                }
                anyEnabled && a11yReady -> {
                    setText(R.string.content_block_badge_active)
                    setTextColor(context.getColor(R.color.accent_primary))
                }
                anyEnabled && !a11yReady -> {
                    setText(R.string.content_block_badge_need_a11y)
                    setTextColor(context.getColor(R.color.status_missing))
                }
                else -> {
                    setText(R.string.content_block_badge_need_a11y)
                    setTextColor(context.getColor(R.color.text_secondary))
                }
            }
        }
        tvA11yWarning?.visibility = if (anyEnabled && !a11yReady) View.VISIBLE else View.GONE

        renderDomainChips(config.customBlockedDomains)
    }

    private fun bindGuardedSwitch(
        switchView: MaterialSwitch?,
        labelResId: Int,
        applyChange: (ContentBlockConfig, Boolean) -> ContentBlockConfig
    ) {
        switchView?.setOnCheckedChangeListener { _, checked ->
            if (bindingSilently) return@setOnCheckedChangeListener
            val current = prefs.getContentBlockConfig()
            if (checked || !current.disableFrictionEnabled) {
                updateConfig { applyChange(it, checked) }
                return@setOnCheckedChangeListener
            }
            val label = context.getString(labelResId)
            setSwitchSilently(switchView, true)
            onRequestFriction(
                context.getString(R.string.content_block_friction_dialog_disable_title, label),
                context.getString(R.string.content_block_friction_dialog_disable_subtitle),
                current.effectiveFrictionConfig()
            ) { reason ->
                updateConfig { applyChange(it, false) }
                recordFrictionLog("Tắt chặn $label", reason)
                Toast.makeText(
                    context,
                    context.getString(R.string.content_block_friction_toast_disabled, label),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun setSwitchSilently(switchView: MaterialSwitch?, checked: Boolean) {
        if (switchView == null) return
        bindingSilently = true
        try {
            switchView.isChecked = checked
        } finally {
            bindingSilently = false
        }
    }

    private fun checkFrictionButtonSilently(level: FrictionLevel) {
        val targetId = frictionLevelToButtonId(level)
        bindingSilently = true
        try {
            toggleFrictionLevel?.check(targetId)
        } finally {
            bindingSilently = false
        }
    }

    private fun frictionLevelToButtonId(level: FrictionLevel): Int = when (level) {
        FrictionLevel.GENTLE -> R.id.btnContentFrictionGentle
        FrictionLevel.MEDIUM -> R.id.btnContentFrictionMedium
        FrictionLevel.HARD -> R.id.btnContentFrictionHard
        FrictionLevel.EXTREME -> R.id.btnContentFrictionExtreme
    }

    private fun buttonIdToFrictionLevel(id: Int): FrictionLevel = when (id) {
        R.id.btnContentFrictionGentle -> FrictionLevel.GENTLE
        R.id.btnContentFrictionHard -> FrictionLevel.HARD
        R.id.btnContentFrictionExtreme -> FrictionLevel.EXTREME
        else -> FrictionLevel.MEDIUM
    }

    private fun frictionLevelShortLabel(level: FrictionLevel): String = when (level) {
        FrictionLevel.GENTLE -> context.getString(R.string.content_block_friction_gentle)
        FrictionLevel.MEDIUM -> context.getString(R.string.content_block_friction_medium)
        FrictionLevel.HARD -> context.getString(R.string.content_block_friction_hard)
        FrictionLevel.EXTREME -> context.getString(R.string.content_block_friction_extreme)
    }

    private fun recordFrictionLog(summary: String, reason: String) {
        prefs.recordLogEvent("FRICTION", context.packageName, summary, 0, reason = reason)
        onHistoryChanged()
    }

    private fun updateConfig(transform: (ContentBlockConfig) -> ContentBlockConfig) {
        val updated = transform(prefs.getContentBlockConfig())
        prefs.saveContentBlockConfig(updated)
        refresh()
    }

    private fun addCustomDomainFromInput() {
        val raw = etCustomDomain?.text?.toString()
        val normalized = ContentBlocker.normalizeCustomRule(raw)
        if (normalized == null) {
            Toast.makeText(context, R.string.content_block_toast_invalid_domain, Toast.LENGTH_SHORT).show()
            return
        }
        val current = prefs.getContentBlockConfig()
        if (normalized in current.customBlockedDomains) {
            Toast.makeText(context, R.string.content_block_toast_duplicate_domain, Toast.LENGTH_SHORT).show()
            etCustomDomain?.text?.clear()
            return
        }
        if (current.customBlockedDomains.size >= ContentBlocker.MAX_CUSTOM_DOMAINS) {
            Toast.makeText(context, R.string.content_block_toast_limit_domains, Toast.LENGTH_SHORT).show()
            return
        }
        etCustomDomain?.text?.clear()
        updateConfig { it.copy(customBlockedDomains = it.customBlockedDomains + normalized) }
        Toast.makeText(context, context.getString(R.string.content_block_toast_added_domain, normalized), Toast.LENGTH_SHORT).show()
    }

    private fun renderDomainChips(domains: List<String>) {
        val group = chipGroupDomains ?: return
        group.removeAllViews()
        tvDomainsEmpty?.visibility = if (domains.isEmpty()) View.VISIBLE else View.GONE
        for (domain in domains) {
            val chip = Chip(context).apply {
                text = domain
                isCloseIconVisible = true
                contentDescription = context.getString(R.string.content_block_chip_remove_desc, domain)
                setOnCloseIconClickListener {
                    val current = prefs.getContentBlockConfig()
                    if (!current.disableFrictionEnabled) {
                        updateConfig { cfg ->
                            cfg.copy(customBlockedDomains = cfg.customBlockedDomains.filterNot { d -> d == domain })
                        }
                        return@setOnCloseIconClickListener
                    }
                    onRequestFriction(
                        context.getString(R.string.content_block_friction_dialog_remove_domain_title, domain),
                        context.getString(R.string.content_block_friction_dialog_remove_domain_subtitle),
                        current.effectiveFrictionConfig()
                    ) { reason ->
                        updateConfig { cfg ->
                            cfg.copy(customBlockedDomains = cfg.customBlockedDomains.filterNot { d -> d == domain })
                        }
                        recordFrictionLog("Xóa chặn web $domain", reason)
                        Toast.makeText(
                            context,
                            context.getString(R.string.content_block_friction_toast_removed_domain, domain),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            group.addView(chip)
        }
    }

    private fun renderScheduleWindows(windows: List<ScheduleWindow>) {
        val container = containerScheduleWindows ?: return
        container.removeAllViews()
        val inflater = LayoutInflater.from(context)

        windows.forEachIndexed { index, win ->
            val itemView = inflater.inflate(R.layout.item_content_schedule_window, container, false)
            val tvTitle = itemView.findViewById<TextView>(R.id.tvContentWinTitle)
            val tvDuration = itemView.findViewById<TextView>(R.id.tvContentWinDuration)
            val swEnabled = itemView.findViewById<MaterialSwitch>(R.id.switchContentWinEnabled)
            val btnRemove = itemView.findViewById<MaterialButton>(R.id.btnRemoveContentWin)
            val btnStart = itemView.findViewById<MaterialButton>(R.id.btnContentWinStart)
            val btnEnd = itemView.findViewById<MaterialButton>(R.id.btnContentWinEnd)
            val chipGroupDays = itemView.findViewById<ChipGroup>(R.id.chipGroupContentWinDays)

            val rangeLabel = ScheduleHelper.formatWindowRange(win)
            tvTitle.text = context.getString(R.string.content_block_schedule_window_title, index + 1)
            val durationMin = ScheduleHelper.windowDurationMinutes(win)
            val durText = if (durationMin % 60 == 0) "${durationMin / 60} giờ" else "${durationMin / 60}g${durationMin % 60}p"
            tvDuration.text = if (ScheduleHelper.isOvernightWindow(win)) "Qua đêm · $durText" else durText

            btnStart.text = ScheduleHelper.formatTime(win.startHour, win.startMinute)
            btnEnd.text = ScheduleHelper.formatTime(win.endHour, win.endMinute)

            swEnabled.isChecked = win.enabled
            swEnabled.setOnCheckedChangeListener { _, checked ->
                if (bindingSilently || checked == win.enabled) return@setOnCheckedChangeListener
                val current = prefs.getContentBlockConfig()
                if (checked || !current.needsFrictionForScheduleWeakening()) {
                    replaceScheduleWindow(win.id) { it.copy(enabled = checked) }
                    return@setOnCheckedChangeListener
                }
                setSwitchSilently(swEnabled, true)
                onRequestFriction(
                    context.getString(R.string.content_block_schedule_dialog_disable_win_title, rangeLabel),
                    context.getString(R.string.content_block_schedule_dialog_disable_win_subtitle),
                    current.effectiveFrictionConfig()
                ) { reason ->
                    replaceScheduleWindow(win.id) { it.copy(enabled = false) }
                    recordFrictionLog("Tắt khung giờ chặn nội dung $rangeLabel", reason)
                }
            }

            btnRemove.setOnClickListener {
                val current = prefs.getContentBlockConfig()
                if (!current.needsFrictionForScheduleWeakening()) {
                    updateConfig { cfg -> cfg.copy(scheduleWindows = cfg.scheduleWindows.filterNot { it.id == win.id }) }
                    return@setOnClickListener
                }
                onRequestFriction(
                    context.getString(R.string.content_block_schedule_dialog_remove_title, rangeLabel),
                    context.getString(R.string.content_block_schedule_dialog_remove_subtitle),
                    current.effectiveFrictionConfig()
                ) { reason ->
                    updateConfig { cfg -> cfg.copy(scheduleWindows = cfg.scheduleWindows.filterNot { it.id == win.id }) }
                    recordFrictionLog("Xóa khung giờ chặn nội dung $rangeLabel", reason)
                }
            }

            btnStart.setOnClickListener {
                TimePickerDialog(context, { _, h, m ->
                    if (h == win.startHour && m == win.startMinute) return@TimePickerDialog
                    applyGuardedWindowEdit(win.id, rangeLabel) { it.copy(startHour = h, startMinute = m) }
                }, win.startHour, win.startMinute, true).show()
            }

            btnEnd.setOnClickListener {
                TimePickerDialog(context, { _, h, m ->
                    if (h == win.endHour && m == win.endMinute) return@TimePickerDialog
                    applyGuardedWindowEdit(win.id, rangeLabel) { it.copy(endHour = h, endMinute = m) }
                }, win.endHour, win.endMinute, true).show()
            }

            ScheduleHelper.DAY_ORDER.forEach { dayConst ->
                val chip = Chip(context).apply {
                    text = dayShortLabel(dayConst)
                    isCheckable = true
                    isChecked = dayConst in win.activeDays
                    setEnsureMinTouchTargetSize(true)
                    setOnClickListener {
                        val removingDay = dayConst in win.activeDays
                        if (removingDay && win.activeDays.size <= 1) {
                            isChecked = true
                            Toast.makeText(context, R.string.content_block_schedule_toast_empty_days, Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        val nextDays = if (removingDay) win.activeDays - dayConst else win.activeDays + dayConst
                        val current = prefs.getContentBlockConfig()
                        if (!removingDay || !current.needsFrictionForScheduleWeakening()) {
                            replaceScheduleWindow(win.id) { it.copy(activeDays = nextDays) }
                        } else {
                            isChecked = true
                            onRequestFriction(
                                context.getString(R.string.content_block_schedule_dialog_edit_title),
                                context.getString(R.string.content_block_schedule_dialog_edit_subtitle, rangeLabel),
                                current.effectiveFrictionConfig()
                            ) { reason ->
                                replaceScheduleWindow(win.id) { it.copy(activeDays = nextDays) }
                                recordFrictionLog("Bớt ngày trong khung giờ chặn $rangeLabel", reason)
                            }
                        }
                    }
                }
                chipGroupDays.addView(chip)
            }

            container.addView(itemView)
        }
    }

    private fun applyGuardedWindowEdit(
        windowId: String,
        rangeLabel: String,
        transform: (ScheduleWindow) -> ScheduleWindow
    ) {
        val current = prefs.getContentBlockConfig()
        if (!current.needsFrictionForScheduleWeakening()) {
            replaceScheduleWindow(windowId, transform)
            return
        }
        onRequestFriction(
            context.getString(R.string.content_block_schedule_dialog_edit_title),
            context.getString(R.string.content_block_schedule_dialog_edit_subtitle, rangeLabel),
            current.effectiveFrictionConfig()
        ) { reason ->
            replaceScheduleWindow(windowId, transform)
            recordFrictionLog("Chỉnh khung giờ chặn nội dung $rangeLabel", reason)
        }
    }

    private fun replaceScheduleWindow(
        windowId: String,
        transform: (ScheduleWindow) -> ScheduleWindow
    ) {
        updateConfig { cfg ->
            cfg.copy(
                scheduleWindows = cfg.scheduleWindows.map { w ->
                    if (w.id == windowId) transform(w) else w
                }
            )
        }
    }

    private fun dayShortLabel(dayConst: Int): String = when (dayConst) {
        Calendar.MONDAY -> "T2"
        Calendar.TUESDAY -> "T3"
        Calendar.WEDNESDAY -> "T4"
        Calendar.THURSDAY -> "T5"
        Calendar.FRIDAY -> "T6"
        Calendar.SATURDAY -> "T7"
        Calendar.SUNDAY -> "CN"
        else -> "?"
    }
}
