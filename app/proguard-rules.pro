# Giữ nguyên AccessibilityService khi bật R8/ProGuard ở bản release
-keep public class com.coloros.shield.AppBlockerService { *; }
-keep public class com.coloros.shield.OverlayBlocker { *; }
