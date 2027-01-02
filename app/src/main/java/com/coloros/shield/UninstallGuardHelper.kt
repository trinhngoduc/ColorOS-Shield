package com.coloros.shield

import java.text.Normalizer
import java.util.Locale

/**
 * Logic thuần cho khóa chống gỡ cài đặt:
 * Yêu cầu người dùng thử gỡ/xóa ColorOS Shield đủ [REQUIRED_ATTEMPTS] lần
 * trong vòng [WINDOW_MS] (15 phút trượt) mới mở khóa tạm thời [UNLOCK_GRACE_MS] (5 phút)
 * để có thể hoàn tất thao tác gỡ ứng dụng.
 */
object UninstallGuardHelper {
    const val REQUIRED_ATTEMPTS = 7
    const val WINDOW_MS = 15L * 60_000L
    const val UNLOCK_GRACE_MS = 5L * 60_000L
    const val ATTEMPT_COOLDOWN_MS = 2_500L
    private const val MAX_FUTURE_SKEW_MS = 60_000L

    private val PACKAGE_INSTALLER_PACKAGES = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.oplus.packageinstaller",
        "com.coloros.packageinstaller"
    )

    private val SETTINGS_DETAIL_PACKAGES = buildSet {
        addAll(SystemGuardPackages.SETTINGS_CORE_PACKAGES)
        addAll(SystemGuardPackages.SETTINGS_COMPANION_PACKAGES)
        add("com.android.permissioncontroller")
        add("com.google.android.permissioncontroller")
        add("com.oplus.permissioncontroller")
    }

    private val LAUNCHER_PACKAGES = setOf(
        "com.android.launcher",
        "com.android.launcher3",
        "com.oplus.launcher",
        "com.coloros.launcher",
        "com.oppo.launcher"
    )

    val UNINSTALL_GUARD_PACKAGES: Set<String> =
        PACKAGE_INSTALLER_PACKAGES + SETTINGS_DETAIL_PACKAGES + LAUNCHER_PACKAGES

    private val INSTALLER_UNINSTALL_KEYWORDS = listOf(
        "go cai dat",
        "go bo",
        "xoa ung dung",
        "xoa khoi thiet bi",
        "uninstall",
        "delete app",
        "remove app"
    )

    private val CONFIRM_DIALOG_PHRASES = listOf(
        "ban co muon go",
        "muon go cai dat",
        "go cai dat ung dung",
        "ban co muon xoa ung dung",
        "xoa ung dung nay",
        "xoa khoi thiet bi",
        "do you want to uninstall",
        "uninstall this app",
        "this app will be uninstalled",
        "will delete all app data",
        "xoa tat ca du lieu"
    )

    private val LAUNCHER_MENU_EXCLUSIONS = listOf(
        "thong tin ung dung",
        "app info",
        "chia se",
        "share",
        "sua man hinh",
        "them vao",
        "add to",
        "widget",
        "tien ich"
    )

    private val HOME_LONG_PRESS_EXCLUSIONS = listOf(
        "sua man hinh",
        "edit home",
        "widget",
        "tien ich",
        "them vao",
        "add to",
        "chia se",
        "share"
    )

    private val RECENTS_MENU_EXCLUSIVE_MARKERS = setOf(
        "cua so noi",
        "floating window",
        "che do chia",
        "split screen",
        "an noi dung",
        "hide content",
        "mo khoa",
        "unlock",
        "quan ly",
        "manage"
    )

    private val RECENTS_MENU_ALL_MARKERS = RECENTS_MENU_EXCLUSIVE_MARKERS + setOf(
        "thong tin ung dung",
        "app info",
        "khoa",
        "lock",
        "da khoa",
        "chua khoa",
        "locked",
        "unlocked",
        "dang chay",
        "running"
    )

    private val RECENTS_CLEAR_ALL_LABELS = setOf(
        "xoa tat ca",
        "dong tat ca",
        "clear all",
        "close all",
        "don dep",
        "clean all"
    )

    private val HOME_WORKSPACE_MARKERS = setOf(
        "tim kiem",
        "search",
        "hinh nen",
        "chu de",
        "sap xep",
        "cai dat man hinh"
    )

    private val APP_INFO_MARKERS = listOf(
        "buoc dung",
        "force stop",
        "go cai dat",
        "uninstall",
        "quan ly thong bao",
        "notifications",
        "muc su dung pin",
        "battery usage",
        "battery",
        "su dung du lieu",
        "mobile data",
        "luu tru",
        "storage",
        "mo theo mac dinh",
        "open by default",
        "thong tin ung dung",
        "app info",
        "quyen",
        "permissions"
    )

    private val FORCE_STOP_CONFIRM_PHRASES = listOf(
        "neu ban buoc dung",
        "bi buoc dung",
        "buoc dung lai",
        "co the xay ra loi",
        "xay ra loi",
        "co the gay ra hanh vi",
        "co the gay loi",
        "gay ra loi",
        "hoat dong khong binh thuong",
        "khong hoat dong binh thuong",
        "ung dung se ngung hoat dong",
        "if you force stop",
        "may cause it to misbehave",
        "misbehave",
        "force stop?"
    )

    private val ACCESSIBILITY_CONTEXT_KEYWORDS = listOf(
        "tro nang",
        "accessibility",
        "su dung dich vu",
        "use service",
        "dung dich vu",
        "stop service",
        "quyen truy cap"
    )

    private val ACCESSIBILITY_DISABLE_PHRASES = listOf(
        "nhan ok de dung",
        "tap ok to stop",
        "ban co muon dung",
        "ban co muon tat",
        "ngung su dung",
        "stop using",
        "turn off",
        "dung dich vu",
        "stop service",
        "tat dich vu",
        "khong cho phep",
        "se ngung hoat dong"
    )

    private val GENERAL_SETTINGS_EXCLUSIONS = listOf(
        "wi-fi",
        "wifi",
        "bluetooth",
        "che do may bay",
        "airplane mode",
        "man hinh va do sang",
        "am thanh va rung"
    )

    enum class SelfGuardAction(val guardType: String) {
        UNINSTALL_CONFIRM("uninstall"),
        FORCE_STOP_CONFIRM("force_stop"),
        ACCESSIBILITY_DISABLE_CONFIRM("accessibility"),
        APP_INFO_LOCK("self_app_info"),
        RECENTS_MENU_LOCK("recents_menu")
    }

    data class AttemptEvaluation(
        val attemptTimestamps: List<Long>,
        val lastEventMs: Long,
        val unlockedUntilMs: Long,
        val counted: Boolean,
        val unlockedNow: Boolean,
        val alreadyUnlocked: Boolean,
        val attemptCount: Int,
        val remainingWindowMs: Long
    )

    fun isUninstallGuardCandidate(packageName: String?): Boolean {
        return !packageName.isNullOrBlank() && packageName in UNINSTALL_GUARD_PACKAGES
    }

    fun pruneAttempts(timestamps: List<Long>, nowMs: Long): List<Long> {
        return timestamps
            .filter { ts ->
                ts > 0L &&
                    ts <= nowMs + MAX_FUTURE_SKEW_MS &&
                    (nowMs - ts) <= WINDOW_MS
            }
            .sorted()
    }

    fun isUnlockedNow(unlockedUntilMs: Long, nowMs: Long): Boolean {
        return unlockedUntilMs > nowMs
    }

    fun remainingWindowMs(timestamps: List<Long>, nowMs: Long): Long {
        val valid = pruneAttempts(timestamps, nowMs)
        if (valid.isEmpty()) return 0L
        val oldest = valid.first()
        return (oldest + WINDOW_MS - nowMs).coerceAtLeast(0L)
    }

    fun evaluateAttempt(
        timestamps: List<Long>,
        lastEventMs: Long,
        unlockedUntilMs: Long,
        nowMs: Long
    ): AttemptEvaluation {
        if (isUnlockedNow(unlockedUntilMs, nowMs)) {
            return AttemptEvaluation(
                attemptTimestamps = emptyList(),
                lastEventMs = lastEventMs,
                unlockedUntilMs = unlockedUntilMs,
                counted = false,
                unlockedNow = true,
                alreadyUnlocked = true,
                attemptCount = REQUIRED_ATTEMPTS,
                remainingWindowMs = (unlockedUntilMs - nowMs).coerceAtLeast(0L)
            )
        }

        val pruned = pruneAttempts(timestamps, nowMs)

        // Cooldown chống 1 hộp thoại phát nhiều sự kiện Trợ năng liên tiếp bị đếm thành nhiều lần.
        if (lastEventMs > 0L && nowMs >= lastEventMs && (nowMs - lastEventMs) < ATTEMPT_COOLDOWN_MS) {
            return AttemptEvaluation(
                attemptTimestamps = pruned,
                lastEventMs = lastEventMs,
                unlockedUntilMs = 0L,
                counted = false,
                unlockedNow = false,
                alreadyUnlocked = false,
                attemptCount = pruned.size,
                remainingWindowMs = remainingWindowMs(pruned, nowMs)
            )
        }

        val updated = (pruned + nowMs).sorted().takeLast(REQUIRED_ATTEMPTS)
        return if (updated.size >= REQUIRED_ATTEMPTS) {
            AttemptEvaluation(
                attemptTimestamps = emptyList(),
                lastEventMs = nowMs,
                unlockedUntilMs = nowMs + UNLOCK_GRACE_MS,
                counted = true,
                unlockedNow = true,
                alreadyUnlocked = false,
                attemptCount = REQUIRED_ATTEMPTS,
                remainingWindowMs = UNLOCK_GRACE_MS
            )
        } else {
            AttemptEvaluation(
                attemptTimestamps = updated,
                lastEventMs = nowMs,
                unlockedUntilMs = 0L,
                counted = true,
                unlockedNow = false,
                alreadyUnlocked = false,
                attemptCount = updated.size,
                remainingWindowMs = remainingWindowMs(updated, nowMs)
            )
        }
    }

    /**
     * Chỉ trả về true khi hộp thoại hiện tại thực sự đang xác nhận gỡ cài đặt CHÍNH app này.
     * Tuyệt đối KHÔNG chặn:
     * - Màn hình Thông tin ứng dụng khi người dùng mở để cấp quyền.
     * - Menu nhấn giữ icon trên Launcher.
     * - Hộp thoại gỡ các ứng dụng khác.
     */
    fun isUninstallPromptForSelf(
        packageName: String?,
        ownPackageName: String,
        appName: String,
        windowTexts: Collection<String>
    ): Boolean {
        if (!isUninstallGuardCandidate(packageName) || windowTexts.isEmpty()) return false

        val normalizedItems = windowTexts
            .map { normalize(it) }
            .filter { it.isNotBlank() }
        if (normalizedItems.isEmpty()) return false

        val combined = normalizedItems.joinToString(" | ")

        val normalizedAppName = normalize(appName)
        val normalizedOwnPkg = normalize(ownPackageName)
        val mentionsSelf = (normalizedAppName.length >= 4 && combined.contains(normalizedAppName)) ||
            combined.contains("coloros shield") ||
            (normalizedOwnPkg.isNotBlank() && combined.contains(normalizedOwnPkg))
        if (!mentionsSelf) return false

        val hasExplicitConfirm = CONFIRM_DIALOG_PHRASES.any { combined.contains(it) }
        val hasUninstallWord = INSTALLER_UNINSTALL_KEYWORDS.any { combined.contains(it) }
        val hasCancelWord = normalizedItems.any { it == "huy" || it == "cancel" || it == "khong" || it == "no" }

        return when (packageName) {
            in PACKAGE_INSTALLER_PACKAGES -> {
                hasExplicitConfirm || hasUninstallWord
            }
            in LAUNCHER_PACKAGES -> {
                val looksLikeLongPressMenu = LAUNCHER_MENU_EXCLUSIONS.any { combined.contains(it) }
                if (looksLikeLongPressMenu && !hasExplicitConfirm) {
                    false
                } else {
                    hasExplicitConfirm || (hasUninstallWord && hasCancelWord)
                }
            }
            in SETTINGS_DETAIL_PACKAGES -> {
                // Trên Cài đặt / Thông tin ứng dụng: chỉ chặn hộp thoại xác nhận gỡ cài đặt,
                // tuyệt đối không chặn trang App Info thông thường để người dùng còn cấp quyền.
                hasExplicitConfirm || (hasUninstallWord && hasCancelWord && !combined.contains("buoc dung") && !combined.contains("force stop"))
            }
            else -> false
        }
    }

    /**
     * Cách 1a: Phát hiện hộp thoại xác nhận "Buộc dừng" của chính ColorOS Shield.
     * Bỏ qua trang Thông tin ứng dụng bình thường để không khóa oan khi cấp quyền ngoài Detox.
     */
    fun isForceStopPromptForSelf(
        packageName: String?,
        ownPackageName: String,
        appName: String,
        windowTexts: Collection<String>
    ): Boolean {
        if (packageName !in SETTINGS_DETAIL_PACKAGES || windowTexts.isEmpty()) return false
        val normalizedItems = windowTexts.map { normalize(it) }.filter { it.isNotBlank() }
        if (normalizedItems.isEmpty()) return false
        val combined = normalizedItems.joinToString(" | ")
        if (!mentionsSelf(combined, ownPackageName, appName)) return false

        val hasForceStopWord = combined.contains("buoc dung") || combined.contains("force stop")
        if (!hasForceStopWord) return false

        val hasExplicitPhrase = FORCE_STOP_CONFIRM_PHRASES.any { combined.contains(it) }
        val hasCancelWord = normalizedItems.any { it == "huy" || it == "cancel" }
        val appInfoMarkerCount = APP_INFO_MARKERS.count { marker ->
            marker != "buoc dung" && marker != "force stop" && combined.contains(marker)
        }
        val looksLikeFullAppInfoPage = appInfoMarkerCount >= 2

        return hasExplicitPhrase || (hasCancelWord && !looksLikeFullAppInfoPage)
    }

    /**
     * Cách 1b: Phát hiện hộp thoại xác nhận tắt dịch vụ Trợ năng của chính ColorOS Shield.
     */
    fun isAccessibilityDisablePromptForSelf(
        packageName: String?,
        ownPackageName: String,
        appName: String,
        windowTexts: Collection<String>
    ): Boolean {
        if (packageName !in SETTINGS_DETAIL_PACKAGES || windowTexts.isEmpty()) return false
        val normalizedItems = windowTexts.map { normalize(it) }.filter { it.isNotBlank() }
        if (normalizedItems.isEmpty()) return false
        val combined = normalizedItems.joinToString(" | ")
        if (!mentionsSelf(combined, ownPackageName, appName)) return false

        val hasDisablePhrase = ACCESSIBILITY_DISABLE_PHRASES.any { combined.contains(it) }
        if (!hasDisablePhrase) return false

        val hasAccessibilityContext = ACCESSIBILITY_CONTEXT_KEYWORDS.any { combined.contains(it) }
        val hasDialogButton = normalizedItems.any {
            it == "huy" || it == "cancel" || it == "dung" || it == "stop" || it == "tat" || it == "ok"
        }
        return hasAccessibilityContext && hasDialogButton
    }

    /**
     * Cách 2: Khi đang bật Detox (khóa cứng có thời hạn), nhận diện đúng trang Thông tin ứng dụng
     * hoặc trang cài đặt Trợ năng của riêng ColorOS Shield.
     * Tuyệt đối KHÔNG chặn Wi-Fi, Bluetooth, Pin hay cài đặt của các app khác.
     */
    fun isSelfAppInfoOrAccessibilityScreen(
        packageName: String?,
        ownPackageName: String,
        appName: String,
        windowTexts: Collection<String>
    ): Boolean {
        if (packageName !in SETTINGS_DETAIL_PACKAGES || windowTexts.isEmpty()) return false
        val normalizedItems = windowTexts.map { normalize(it) }.filter { it.isNotBlank() }
        if (normalizedItems.isEmpty()) return false
        val combined = normalizedItems.joinToString(" | ")
        if (!mentionsSelf(combined, ownPackageName, appName)) return false
        if (GENERAL_SETTINGS_EXCLUSIONS.count { combined.contains(it) } >= 2) return false

        val appInfoMarkerCount = APP_INFO_MARKERS.count { combined.contains(it) }
        val isAppInfoPage = appInfoMarkerCount >= 2

        val isAccessibilityDetail = (combined.contains("tro nang") || combined.contains("accessibility")) &&
            (combined.contains("su dung dich vu") || combined.contains("use service") ||
                combined.contains("phim tat") || combined.contains("shortcut") ||
                combined.contains("mo ta") || combined.contains("description") ||
                combined.contains("dich vu") || combined.contains("service")) &&
            !combined.contains("ung dung da tai") // tránh chặn danh sách chung chứa nhiều app khác

        return isAppInfoPage || isAccessibilityDetail
    }

    /**
     * Chặn menu `•••` Đa nhiệm, màn `Quản lý` chạy nền hoặc màn Đa nhiệm có nút `Xóa tất cả` /
     * `Đóng tất cả` khi xuất hiện thẻ ColorOS Shield.
     * TUYỆT ĐỐI KHÔNG dựa vào viewId `task`/`recents`/`overview` của Launcher (Quickstep luôn
     * giữ sẵn các view ẩn này trong màn hình chính gây chặn nhầm toàn bộ Home screen!).
     */
    fun isRecentsScreenForSelf(
        packageName: String?,
        ownPackageName: String,
        appName: String,
        windowTexts: Collection<String>
    ): Boolean {
        if (packageName !in LAUNCHER_PACKAGES || windowTexts.isEmpty()) return false
        val normalizedItems = windowTexts.map { normalize(it) }.filter { it.isNotBlank() }
        if (normalizedItems.isEmpty()) return false
        val combined = normalizedItems.joinToString(" | ")
        if (!mentionsSelf(combined, ownPackageName, appName)) return false
        if (HOME_LONG_PRESS_EXCLUSIONS.any { combined.contains(it) }) return false

        val itemSet = normalizedItems.toSet()
        if (HOME_WORKSPACE_MARKERS.any { it in itemSet }) {
            return false
        }
        // Dấu hiệu rõ ràng của màn hình Đa nhiệm (không bao giờ xuất hiện trên Home screen)
        if (RECENTS_CLEAR_ALL_LABELS.any { it in itemSet }) {
            return true
        }
        // Dấu hiệu menu `•••` Đa nhiệm hoặc màn `Quản lý` khóa nền của ColorOS
        val hasExclusiveMarker = RECENTS_MENU_EXCLUSIVE_MARKERS.any { it in itemSet }
        if (!hasExclusiveMarker) return false
        return RECENTS_MENU_ALL_MARKERS.count { it in itemSet } >= 2
    }

    /**
     * Luôn phát hiện hộp thoại Gỡ cài đặt / Buộc dừng / Tắt Trợ năng, trang Thông tin ứng dụng
     * / Trợ năng và menu `•••` / màn `Quản lý` / Đa nhiệm có thẻ ColorOS Shield.
     */
    fun detectSelfGuardAction(
        packageName: String?,
        ownPackageName: String,
        appName: String,
        windowTexts: Collection<String>
    ): SelfGuardAction? {
        if (isUninstallPromptForSelf(packageName, ownPackageName, appName, windowTexts)) {
            return SelfGuardAction.UNINSTALL_CONFIRM
        }
        if (isForceStopPromptForSelf(packageName, ownPackageName, appName, windowTexts)) {
            return SelfGuardAction.FORCE_STOP_CONFIRM
        }
        if (isAccessibilityDisablePromptForSelf(packageName, ownPackageName, appName, windowTexts)) {
            return SelfGuardAction.ACCESSIBILITY_DISABLE_CONFIRM
        }
        if (isRecentsScreenForSelf(packageName, ownPackageName, appName, windowTexts)) {
            return SelfGuardAction.RECENTS_MENU_LOCK
        }
        if (isSelfAppInfoOrAccessibilityScreen(packageName, ownPackageName, appName, windowTexts)) {
            return SelfGuardAction.APP_INFO_LOCK
        }
        return null
    }

    private fun mentionsSelf(combined: String, ownPackageName: String, appName: String): Boolean {
        val normalizedAppName = normalize(appName)
        val normalizedOwnPkg = normalize(ownPackageName)
        return (normalizedAppName.length >= 4 && combined.contains(normalizedAppName)) ||
            combined.contains("coloros shield") ||
            (normalizedOwnPkg.isNotBlank() && combined.contains(normalizedOwnPkg))
    }

    fun formatRemainingVietnamese(ms: Long): String {
        val totalSec = ((ms.coerceAtLeast(0L) + 999L) / 1000L).toInt()
        if (totalSec <= 0) return "0 giây"
        val minutes = totalSec / 60
        val seconds = totalSec % 60
        return when {
            minutes > 0 && seconds > 0 -> "$minutes phút $seconds giây"
            minutes > 0 -> "$minutes phút"
            else -> "$seconds giây"
        }
    }

    fun normalize(input: String): String {
        if (input.isBlank()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
