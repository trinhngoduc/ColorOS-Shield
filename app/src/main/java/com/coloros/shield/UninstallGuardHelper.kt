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

    private val SETTINGS_DETAIL_PACKAGES = setOf(
        "com.oplus.appdetail",
        "com.coloros.appdetail",
        "com.oplus.appmanager",
        "com.coloros.appmanager",
        "com.android.settings",
        "com.oplus.settings",
        "com.coloros.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.oplus.permissioncontroller"
    )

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
