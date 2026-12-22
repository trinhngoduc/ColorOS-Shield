package com.coloros.shield

/**
 * Các gói hệ thống Android 12+ / ColorOS bật cờ `setHideOverlayWindows(true)` khiến lớp phủ
 * `TYPE_APPLICATION_OVERLAY` bị hệ điều hành tự ẩn ngay khi hiển thị trên màn hình
 * "Thông tin ứng dụng" / "Cài đặt" / "Quyền ứng dụng".
 *
 * Khi người dùng chủ động thêm Cài đặt (hoặc các gói quản lý này) vào nhóm chặn, dịch vụ sẽ dùng
 * `BlockerActivity` toàn màn hình thay cho lớp phủ (kèm cơ chế đá về Home trên Trợ năng).
 */
object SystemGuardPackages {

    const val ANDROID_SETTINGS_PACKAGE = "com.android.settings"

    /**
     * Các gói chính của ứng dụng Cài đặt trên AOSP và ColorOS/OxygenOS 14–16.
     */
    val SETTINGS_CORE_PACKAGES: Set<String> = setOf(
        ANDROID_SETTINGS_PACKAGE,
        "com.oplus.settings",
        "com.coloros.settings"
    )

    /**
     * Các gói phụ mà ColorOS/OxygenOS mở song song với biểu tượng bánh răng Cài đặt
     * (ví dụ màn hình "Thông tin về ứng dụng", Quản lý quyền, Trung tâm bảo mật / App Detail).
     */
    val SETTINGS_COMPANION_PACKAGES: Set<String> = setOf(
        "com.oplus.appdetail",
        "com.coloros.appdetail",
        "com.oplus.safecenter",
        "com.coloros.safecenter",
        "com.oplus.securitypermission",
        "com.coloros.securitypermission",
        "com.oplus.appmanager",
        "com.coloros.appmanager"
    )

    val HIDE_OVERLAY_SENSITIVE_PACKAGES: Set<String> = buildSet {
        addAll(SETTINGS_CORE_PACKAGES)
        addAll(SETTINGS_COMPANION_PACKAGES)
        add("com.android.packageinstaller")
        add("com.google.android.packageinstaller")
        add("com.oplus.packageinstaller")
        add("com.android.permissioncontroller")
        add("com.google.android.permissioncontroller")
        add("com.oplus.permissioncontroller")
    }

    /**
     * Trả về true nếu gói hệ thống này có thể ẩn `TYPE_APPLICATION_OVERLAY` trên Android 12+.
     */
    fun isHideOverlaySensitive(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return packageName in HIDE_OVERLAY_SENSITIVE_PACKAGES
    }

    /**
     * Trả về tên gói dùng để tra luật chặn (có thể khác [observedPackage] nếu ColorOS mở
     * gói Cài đặt / App Info khác trong khi người dùng đã thêm một gói Cài đặt vào nhóm chặn).
     */
    fun resolveEffectiveRulePackage(
        observedPackage: String?,
        isPackageBlocked: (String) -> Boolean
    ): String? {
        if (observedPackage.isNullOrBlank()) return null
        if (isPackageBlocked(observedPackage)) return observedPackage
        if (observedPackage in SETTINGS_CORE_PACKAGES || observedPackage in SETTINGS_COMPANION_PACKAGES) {
            return SETTINGS_CORE_PACKAGES.firstOrNull(isPackageBlocked)
        }
        return null
    }
}
