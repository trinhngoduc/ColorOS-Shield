package com.coloros.shield

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

/**
 * Hỗ trợ phát hiện và đóng cửa sổ nổi (Flexible Window / Floating / Mini Window) của đúng
 * ứng dụng đang bị chặn trên ColorOS bằng dịch vụ Trợ năng.
 *
 * Trên ColorOS mới, cửa sổ nổi KHÔNG có nút đóng (`×`) trực tiếp — khi bấm Home cửa sổ chỉ
 * bị thu nhỏ vào góc. Cách đóng sạch hoàn toàn là mở Lịch sử ứng dụng (Recents) và vuốt bỏ
 * thẻ ứng dụng tương ứng (việc này tự động tắt luôn cửa sổ nổi), sau đó quay về Home.
 */
object FloatingWindowCloser {

    private const val MAX_NODES_SCANNED = 160

    data class SwipeSpec(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val durationMs: Long
    )

    data class RecentsTarget(
        val cardBounds: Rect,
        val closeButtonBounds: Rect?,
        val closeNode: AccessibilityNodeInfo?
    )

    private val RECENTS_PACKAGE_KEYWORDS = listOf(
        "launcher",
        "recents",
        "overview",
        "systemui"
    )

    private val CLEAR_ALL_FORBIDDEN_KEYWORDS = listOf(
        "clear all",
        "close all",
        "xóa tất cả",
        "xoá tất cả",
        "đóng tất cả",
        "dọn dẹp",
        "clean all",
        "clear_all",
        "btn_clear",
        "clear_button"
    )

    private val RECENTS_CLOSE_ID_KEYWORDS = listOf(
        "task_close",
        "btn_close",
        "dismiss_task",
        "snapshot_close",
        "clear_task",
        "close_task"
    )

    private val RECENTS_CLOSE_LABELS = setOf(
        "đóng",
        "xóa",
        "xoá",
        "close",
        "dismiss",
        "remove"
    )

    private val CLOSE_ID_KEYWORDS = listOf(
        "flexible_close",
        "zoom_close",
        "zoom_dismiss",
        "flexible_dismiss",
        "float_close",
        "floating_close",
        "mini_close",
        "compact_close",
        "pocket_close",
        "handle_close",
        "caption_close",
        "window_close",
        "exit_zoom"
    )

    private val STRICT_CLOSE_LABELS = setOf(
        "đóng",
        "tắt",
        "close",
        "close window",
        "đóng cửa sổ",
        "exit floating window",
        "tắt cửa sổ nổi",
        "dismiss"
    )

    private val EXPAND_ID_KEYWORDS = listOf(
        "flexible_full",
        "zoom_full",
        "zoom_to_full",
        "full_screen",
        "fullscreen",
        "btn_full",
        "maximize",
        "expand_window",
        "caption_maximize",
        "floating_expand"
    )

    private val STRICT_EXPAND_LABELS = setOf(
        "toàn màn hình",
        "phóng to",
        "full screen",
        "fullscreen",
        "maximize",
        "expand"
    )

    /**
     * Cửa sổ được xem là cửa sổ nổi/mini nếu nhỏ hơn rõ rệt so với toàn màn hình
     * (loại trừ IME/thanh trạng thái siêu mảnh).
     */
    fun isLikelyFloatingWindowBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        val w = (right - left).coerceAtLeast(0)
        val h = (bottom - top).coerceAtLeast(0)
        if (w < screenWidth / 7 || h < screenHeight / 9) return false
        return w < (screenWidth * 0.92f) || h < (screenHeight * 0.86f)
    }

    /**
     * Kiểm tra kích thước của một node có hợp lý để là thẻ ứng dụng trong màn hình Lịch sử (Recents) hay không.
     */
    fun isLikelyRecentsCardBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        val w = (right - left).coerceAtLeast(0)
        val h = (bottom - top).coerceAtLeast(0)
        val widthOk = w in (screenWidth * 0.30f).toInt()..(screenWidth * 0.94f).toInt()
        val heightOk = h in (screenHeight * 0.25f).toInt()..(screenHeight * 0.85f).toInt()
        return widthOk && heightOk
    }

    fun isRecentsPackage(packageName: String?): Boolean {
        val pkg = packageName.orEmpty().lowercase(Locale.ROOT)
        if (pkg.isBlank()) return false
        return RECENTS_PACKAGE_KEYWORDS.any { pkg.contains(it) }
    }

    /**
     * Tính toán đường vuốt dọc lên trên để xóa đúng thẻ ứng dụng khỏi Lịch sử (Recents).
     */
    fun computeRecentsSwipeUp(
        cardLeft: Int,
        cardTop: Int,
        cardRight: Int,
        cardBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): SwipeSpec? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val cardW = (cardRight - cardLeft).coerceAtLeast(0)
        val cardH = (cardBottom - cardTop).coerceAtLeast(0)
        if (cardW < screenWidth / 5 || cardH < screenHeight / 6) return null

        val rawCenterX = (cardLeft + cardRight) / 2f
        val safeX = rawCenterX.coerceIn(screenWidth * 0.12f, screenWidth * 0.88f)
        val startY = (cardTop + cardH * 0.65f).coerceIn(screenHeight * 0.35f, screenHeight * 0.78f)
        val endY = (screenHeight * 0.08f).coerceAtMost(startY - screenHeight * 0.32f).coerceAtLeast(16f)
        return SwipeSpec(
            startX = safeX,
            startY = startY,
            endX = safeX,
            endY = endY,
            durationMs = 240L
        )
    }

    /**
     * Kiểm tra nhãn/contentDescription trong màn hình Recents có khớp đúng tên ứng dụng cần đóng không.
     * Bỏ qua các nút "Đóng tất cả" / "Xóa tất cả" để tuyệt đối không làm mất app khác của người dùng.
     */
    fun isRecentsTaskLabelMatch(
        targetLabel: String?,
        nodeText: String?,
        nodeContentDescription: String?
    ): Boolean {
        val target = normalizeText(targetLabel)
        if (target.length < 2) return false

        fun matches(candidateRaw: String?): Boolean {
            val cand = normalizeText(candidateRaw)
            if (cand.isBlank()) return false
            if (CLEAR_ALL_FORBIDDEN_KEYWORDS.any { cand.contains(it) }) return false
            if (cand == target) return true
            // ColorOS thường nối thêm trạng thái sau dấu phẩy/hai chấm/gạch ngang, ví dụ: "TikTok, Đã khóa" hoặc "Shopee - Đang chạy"
            val parts = cand.split(',', ';', ':', '•', '·', '|', '-', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (parts.firstOrNull() == target) return true
            // Hoặc "Đóng TikTok" / "Xóa Shopee"
            val strippedPrefix = cand
                .removePrefix("đóng ")
                .removePrefix("xóa ")
                .removePrefix("xoá ")
                .removePrefix("close ")
                .removePrefix("dismiss ")
                .removePrefix("remove ")
                .trim()
            if (strippedPrefix == target) return true
            return false
        }

        return matches(nodeText) || matches(nodeContentDescription)
    }

    /**
     * Kiểm tra node có phải nút đóng/xóa của RIÊNG một thẻ ứng dụng trong Recents (không phải nút Xóa tất cả).
     */
    fun isRecentsCloseButtonCandidate(
        viewId: String?,
        contentDescription: String?,
        text: String?
    ): Boolean {
        val idLower = viewId.orEmpty().lowercase(Locale.ROOT)
        val descLower = normalizeText(contentDescription)
        val textLower = normalizeText(text)
        if (CLEAR_ALL_FORBIDDEN_KEYWORDS.any { idLower.contains(it) || descLower.contains(it) || textLower.contains(it) }) {
            return false
        }
        if (RECENTS_CLOSE_ID_KEYWORDS.any { idLower.contains(it) }) {
            return true
        }
        if (descLower in RECENTS_CLOSE_LABELS || textLower in RECENTS_CLOSE_LABELS) {
            return true
        }
        return false
    }

    fun isCloseButtonCandidate(
        viewId: String?,
        contentDescription: String?,
        text: String?,
        isFloatingWindow: Boolean
    ): Boolean {
        val idLower = viewId.orEmpty().lowercase(Locale.ROOT)
        if (CLOSE_ID_KEYWORDS.any { idLower.contains(it) }) {
            return true
        }
        if (!isFloatingWindow) return false
        val descNorm = normalizeText(contentDescription)
        if (descNorm in STRICT_CLOSE_LABELS) return true
        val textNorm = normalizeText(text)
        if (textNorm in STRICT_CLOSE_LABELS) return true
        return false
    }

    fun isExpandButtonCandidate(
        viewId: String?,
        contentDescription: String?,
        text: String?,
        isFloatingWindow: Boolean
    ): Boolean {
        val idLower = viewId.orEmpty().lowercase(Locale.ROOT)
        if (EXPAND_ID_KEYWORDS.any { idLower.contains(it) }) {
            return true
        }
        if (!isFloatingWindow) return false
        val descNorm = normalizeText(contentDescription)
        if (descNorm in STRICT_EXPAND_LABELS) return true
        val textNorm = normalizeText(text)
        if (textNorm in STRICT_EXPAND_LABELS) return true
        return false
    }

    fun hasFloatingWindowForPackage(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return findFloatingWindowBounds(windows, targetPackage, screenWidth, screenHeight) != null
    }

    fun isRecentsVisible(
        windows: List<AccessibilityWindowInfo>,
        ownPackage: String
    ): Boolean {
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.type != AccessibilityWindowInfo.TYPE_SYSTEM
            ) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg == ownPackage) continue
                if (!isRecentsPackage(pkg)) continue
                if (windowContainsRecentsHint(root)) {
                    return true
                }
            } catch (_: Throwable) {
                // Ignore transient errors.
            } finally {
                recycleSafely(root)
            }
        }
        return false
    }

    private fun windowContainsRecentsHint(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var scanned = 0
        try {
            while (queue.isNotEmpty() && scanned < 80) {
                val node = queue.removeFirst()
                scanned++
                try {
                    val id = node.viewIdResourceName.orEmpty().lowercase(Locale.ROOT)
                    val desc = normalizeText(node.contentDescription?.toString())
                    val text = normalizeText(node.text?.toString())
                    if (id.contains("task") ||
                        id.contains("recents") ||
                        id.contains("snapshot") ||
                        id.contains("overview") ||
                        desc.contains("xóa tất cả") ||
                        desc.contains("đóng tất cả") ||
                        desc.contains("clear all") ||
                        text.contains("xóa tất cả") ||
                        text.contains("đóng tất cả") ||
                        text.contains("clear all")
                    ) {
                        return true
                    }
                    for (i in 0 until node.childCount) {
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child)
                    }
                } finally {
                    recycleSafely(node)
                }
            }
        } finally {
            while (queue.isNotEmpty()) recycleSafely(queue.removeFirst())
        }
        return false
    }

    /**
     * Tìm thẻ của đúng ứng dụng trong màn hình Lịch sử (Recents).
     * Trả về bounds của thẻ (để vuốt lên xóa) và nút đóng riêng của thẻ nếu có.
     */
    fun findRecentsTarget(
        windows: List<AccessibilityWindowInfo>,
        ownPackage: String,
        targetLabel: String,
        screenWidth: Int,
        screenHeight: Int
    ): RecentsTarget? {
        if (targetLabel.isBlank()) return null

        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.type != AccessibilityWindowInfo.TYPE_SYSTEM
            ) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg == ownPackage || !isRecentsPackage(pkg)) continue

                val matched = searchRecentsCard(root, targetLabel, screenWidth, screenHeight)
                if (matched != null) {
                    return matched
                }
            } catch (_: Throwable) {
                // Ignore transient errors.
            } finally {
                recycleSafely(root)
            }
        }
        return null
    }

    private fun searchRecentsCard(
        root: AccessibilityNodeInfo,
        targetLabel: String,
        screenWidth: Int,
        screenHeight: Int
    ): RecentsTarget? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var scanned = 0
        val tempRect = Rect()

        try {
            while (queue.isNotEmpty() && scanned < MAX_NODES_SCANNED) {
                val node = queue.removeFirst()
                scanned++
                try {
                    val labelMatch = isRecentsTaskLabelMatch(
                        targetLabel = targetLabel,
                        nodeText = node.text?.toString(),
                        nodeContentDescription = node.contentDescription?.toString()
                    )
                    if (labelMatch) {
                        val cardNode = promoteToTaskCard(node, screenWidth, screenHeight)
                        val cardRect = Rect()
                        cardNode.getBoundsInScreen(cardRect)
                        val usableCardRect = if (isLikelyRecentsCardBounds(
                                cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                                screenWidth, screenHeight
                            )
                        ) {
                            cardRect
                        } else {
                            // Nếu launcher không gắn nhãn trực tiếp lên thẻ đầy đủ, dùng cột dọc chứa nhãn đó
                            node.getBoundsInScreen(tempRect)
                            val fallbackCenterX = tempRect.centerX().coerceIn(
                                (screenWidth * 0.16f).toInt(),
                                (screenWidth * 0.84f).toInt()
                            )
                            val halfW = (screenWidth * 0.30f).toInt()
                            Rect(
                                (fallbackCenterX - halfW).coerceAtLeast(0),
                                (screenHeight * 0.22f).toInt(),
                                (fallbackCenterX + halfW).coerceAtMost(screenWidth),
                                (screenHeight * 0.78f).toInt()
                            )
                        }
                        val closeNode = findCloseButtonInSubtree(cardNode)
                        val closeRect = closeNode?.let { Rect().apply { it.getBoundsInScreen(this) } }
                        if (cardNode !== node) {
                            recycleSafely(cardNode)
                        }
                        return RecentsTarget(
                            cardBounds = usableCardRect,
                            closeButtonBounds = closeRect,
                            closeNode = closeNode
                        )
                    }
                    for (i in 0 until node.childCount) {
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child)
                    }
                } finally {
                    recycleSafely(node)
                }
            }
        } finally {
            while (queue.isNotEmpty()) recycleSafely(queue.removeFirst())
        }
        return null
    }

    private fun promoteToTaskCard(
        startNode: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo {
        val rect = Rect()
        startNode.getBoundsInScreen(rect)
        if (isLikelyRecentsCardBounds(rect.left, rect.top, rect.right, rect.bottom, screenWidth, screenHeight)) {
            return startNode
        }
        var current: AccessibilityNodeInfo? = startNode.parent
        var hops = 0
        var best: AccessibilityNodeInfo? = null
        while (current != null && hops < 5) {
            current.getBoundsInScreen(rect)
            val next = current.parent
            if (isLikelyRecentsCardBounds(rect.left, rect.top, rect.right, rect.bottom, screenWidth, screenHeight)) {
                recycleSafely(best)
                best = current
                recycleSafely(next)
                return best
            }
            recycleSafely(current)
            current = next
            hops++
        }
        recycleSafely(current)
        return best ?: startNode
    }

    private fun findCloseButtonInSubtree(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var scanned = 0
        try {
            while (queue.isNotEmpty() && scanned < 32) {
                val node = queue.removeFirst()
                scanned++
                try {
                    if (isRecentsCloseButtonCandidate(
                            viewId = node.viewIdResourceName,
                            contentDescription = node.contentDescription?.toString(),
                            text = node.text?.toString()
                        ) && node.isClickable
                    ) {
                        return AccessibilityNodeInfo.obtain(node)
                    }
                    for (i in 0 until node.childCount) {
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child)
                    }
                } finally {
                    recycleSafely(node)
                }
            }
        } finally {
            while (queue.isNotEmpty()) recycleSafely(queue.removeFirst())
        }
        return null
    }

    private fun findFloatingWindowBounds(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Rect? {
        if (targetPackage.isBlank()) return null
        val bounds = Rect()
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                if (root.packageName?.toString() != targetPackage) continue
                window.getBoundsInScreen(bounds)
                if (isLikelyFloatingWindowBounds(bounds.left, bounds.top, bounds.right, bounds.bottom, screenWidth, screenHeight)) {
                    return Rect(bounds)
                }
            } catch (_: Throwable) {
                // Ignore transient window access failures.
            } finally {
                recycleSafely(root)
            }
        }
        return null
    }

    fun tryClickCloseNode(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        return try {
            clickNodeOrClickableParent(node)
        } finally {
            recycleSafely(node)
        }
    }

    fun tryCloseFloatingWindow(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return searchAndClickAction(windows, targetPackage, screenWidth, screenHeight, expandMode = false)
    }

    fun tryExpandFloatingWindow(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return searchAndClickAction(windows, targetPackage, screenWidth, screenHeight, expandMode = true)
    }

    private fun searchAndClickAction(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int,
        expandMode: Boolean
    ): Boolean {
        if (targetPackage.isBlank()) return false
        val targetBounds = findFloatingWindowBounds(windows, targetPackage, screenWidth, screenHeight)
        val bounds = Rect()

        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.type != AccessibilityWindowInfo.TYPE_SYSTEM
            ) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                val isTargetPkg = pkg == targetPackage
                val isSystemCaption = pkg.contains("systemui") ||
                    pkg.contains("oplus") ||
                    pkg.contains("coloros") ||
                    pkg.contains("flexible") ||
                    pkg.contains("zoom")
                if (!isTargetPkg && !isSystemCaption) continue

                window.getBoundsInScreen(bounds)
                val floating = isLikelyFloatingWindowBounds(
                    bounds.left, bounds.top, bounds.right, bounds.bottom, screenWidth, screenHeight
                )
                val nearTarget = targetBounds != null && Rect(
                    targetBounds.left - 48,
                    targetBounds.top - 180,
                    targetBounds.right + 48,
                    targetBounds.bottom + 48
                ).let { expanded -> Rect.intersects(expanded, bounds) }

                if (!isTargetPkg && !floating && !nearTarget) continue

                val headerBottomY = if (targetBounds != null) {
                    targetBounds.top + (targetBounds.height() * 0.35f).toInt()
                } else {
                    bounds.top + (bounds.height() * 0.35f).toInt()
                }
                if (findAndClickNode(
                        root = root,
                        allowLabelMatch = floating || nearTarget,
                        maxHeaderBottomY = headerBottomY,
                        expandMode = expandMode
                    )
                ) {
                    return true
                }
            } catch (_: Throwable) {
                // Ignore transient Accessibility errors.
            } finally {
                recycleSafely(root)
            }
        }
        return false
    }

    private fun findAndClickNode(
        root: AccessibilityNodeInfo,
        allowLabelMatch: Boolean,
        maxHeaderBottomY: Int,
        expandMode: Boolean
    ): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var scanned = 0
        val nodeRect = Rect()

        try {
            while (queue.isNotEmpty() && scanned < MAX_NODES_SCANNED) {
                val node = queue.removeFirst()
                scanned++
                try {
                    node.getBoundsInScreen(nodeRect)
                    val inHeaderBand = maxHeaderBottomY <= 0 || nodeRect.centerY() <= maxHeaderBottomY
                    val labelAllowed = allowLabelMatch && inHeaderBand
                    val candidate = if (expandMode) {
                        isExpandButtonCandidate(
                            viewId = node.viewIdResourceName,
                            contentDescription = node.contentDescription?.toString(),
                            text = node.text?.toString(),
                            isFloatingWindow = labelAllowed
                        )
                    } else {
                        isCloseButtonCandidate(
                            viewId = node.viewIdResourceName,
                            contentDescription = node.contentDescription?.toString(),
                            text = node.text?.toString(),
                            isFloatingWindow = labelAllowed
                        )
                    }
                    if (candidate && clickNodeOrClickableParent(node)) {
                        return true
                    }
                    val count = node.childCount
                    for (i in 0 until count) {
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child)
                    }
                } finally {
                    recycleSafely(node)
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                recycleSafely(queue.removeFirst())
            }
        }
        return false
    }

    private fun clickNodeOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        var parent: AccessibilityNodeInfo? = node.parent
        var hops = 0
        while (parent != null && hops < 3) {
            val next = parent.parent
            try {
                if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    recycleSafely(next)
                    return true
                }
            } finally {
                recycleSafely(parent)
            }
            parent = next
            hops++
        }
        recycleSafely(parent)
        return false
    }

    private fun normalizeText(raw: String?): String {
        return raw.orEmpty().trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    }

    @Suppress("DEPRECATION")
    fun recycleSafely(node: AccessibilityNodeInfo?) {
        if (node == null) return
        try {
            node.recycle()
        } catch (_: Throwable) {
            // Ignore.
        }
    }
}
