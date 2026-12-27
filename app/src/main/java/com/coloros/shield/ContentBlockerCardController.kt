package com.coloros.shield

import android.content.Context
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText

/**
 * Điều khiển thẻ "Chặn nội dung ngắn & Web" trong tab Bảo vệ.
 * Tách riêng khỏi MainActivity để giữ mã gọn gàng, dễ bảo trì.
 */
class ContentBlockerCardController(
    private val context: Context,
    private val prefs: PrefsManager
) {
    private var rootView: View? = null
    private var tvStatusBadge: TextView? = null
    private var tvA11yWarning: TextView? = null
    private var toggleAction: MaterialButtonToggleGroup? = null
    private var switchYtShorts: MaterialSwitch? = null
    private var switchFbReels: MaterialSwitch? = null
    private var switchIgReels: MaterialSwitch? = null
    private var switchZaloVideo: MaterialSwitch? = null
    private var switchWebFb: MaterialSwitch? = null
    private var switchWebIg: MaterialSwitch? = null
    private var switchWebTiktok: MaterialSwitch? = null
    private var switchWebYtShorts: MaterialSwitch? = null
    private var etCustomDomain: TextInputEditText? = null
    private var btnAddDomain: MaterialButton? = null
    private var chipGroupDomains: ChipGroup? = null
    private var tvDomainsEmpty: TextView? = null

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
        switchWebFb = container.findViewById(R.id.switchBlockWebFacebook)
        switchWebIg = container.findViewById(R.id.switchBlockWebInstagram)
        switchWebTiktok = container.findViewById(R.id.switchBlockWebTiktok)
        switchWebYtShorts = container.findViewById(R.id.switchBlockWebYoutubeShorts)
        etCustomDomain = container.findViewById(R.id.etCustomBlockedDomain)
        btnAddDomain = container.findViewById(R.id.btnAddCustomBlockedDomain)
        chipGroupDomains = container.findViewById(R.id.chipGroupCustomDomains)
        tvDomainsEmpty = container.findViewById(R.id.tvCustomDomainsEmpty)

        toggleAction?.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (bindingSilently || !isChecked) return@addOnButtonCheckedListener
            val action = if (checkedId == R.id.btnContentActionOverlay) {
                ContentBlockAction.OVERLAY
            } else {
                ContentBlockAction.BACK
            }
            updateConfig { it.copy(action = action) }
        }

        switchYtShorts?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockYoutubeShorts = checked) }
        }
        switchFbReels?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockFacebookReels = checked) }
        }
        switchIgReels?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockInstagramReels = checked) }
        }
        switchZaloVideo?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockZaloVideo = checked) }
        }
        switchWebFb?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockWebFacebook = checked) }
        }
        switchWebIg?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockWebInstagram = checked) }
        }
        switchWebTiktok?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockWebTiktok = checked) }
        }
        switchWebYtShorts?.setOnCheckedChangeListener { _, checked ->
            if (!bindingSilently) updateConfig { it.copy(blockWebYoutubeShorts = checked) }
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
            switchWebFb?.isChecked = config.blockWebFacebook
            switchWebIg?.isChecked = config.blockWebInstagram
            switchWebTiktok?.isChecked = config.blockWebTiktok
            switchWebYtShorts?.isChecked = config.blockWebYoutubeShorts
        } finally {
            bindingSilently = false
        }

        val anyEnabled = config.hasAnyEnabled()
        tvStatusBadge?.apply {
            when {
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
                    updateConfig { cfg ->
                        cfg.copy(customBlockedDomains = cfg.customBlockedDomains.filterNot { d -> d == domain })
                    }
                }
            }
            group.addView(chip)
        }
    }
}
