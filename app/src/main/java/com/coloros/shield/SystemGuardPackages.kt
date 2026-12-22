package com.coloros.shield

/**
 * Các gói hệ thống Android 12+ / ColorOS bật cờ `setHideOverlayWindows(true)` khiến lớp phủ
 * `TYPE_APPLICATION_OVERLAY` bị hệ điều hành tự ẩn ngay khi hiển thị trên màn hình
 * "Thông tin ứng dụng" / "Cài đặt" / "Quyền ứng dụng".
 *
 * Khi người dùng chủ động thêm Cài đặt (hoặc các gói quản lý này) vào nhóm chặn, dịch vụ sẽ dùng
 * `BlockerActivity` toàn màn hình thay cho lớp phủ để Android không thể ẩn màn hình chặn.
 */
object SystemGuardPackages {

    const val ANDROID_SETTINGS_PACKAGE = "com.android.settings"

    /**
     * Các gói phụ mà ColorOS/OxygenOS có thể mở song song với biểu tượng bánh răng Cài đặt
     * (ví dụ màn hình "Thông tin về ứng dụng" hoặc Trung tâm bảo mật / App Detail).
     */
    val SETTINGS_COMPANION_PACKAGES: Set<String> = setOf(
        "com.oplus.appdetail",
        "com.coloros.appdetail",
        "com.oplus.safecenter",
        "com.coloros.safecenter"
    )

    val HIDE_OVERLAY_SENSITIVE_PACKAGES: Set<String> = buildSet {
        add(ANDROID_SETTINGS_PACKAGE)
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
     * gói phụ của Cài đặt trong khi người dùng đã thêm `com.android.settings` vào nhóm chặn).
     */
    fun resolveEffectiveRulePackage(
        observedPackage: String?,
        isPackageBlocked: (String) -> Boolean
    ): String? {
        if (observedPackage.isNullOrBlank()) return null
        if (isPackageBlocked(observedPackage)) return observedPackage
        if (observedPackage in SETTINGS_COMPANION_PACKAGES && isPackageBlocked(ANDROID_SETTINGS_PACKAGE)) {
            return ANDROID_SETTINGS_PACKAGE
        }
        return null
    }
}
