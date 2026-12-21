# Giữ nguyên AccessibilityService và TileService khi bật R8/ProGuard ở bản release
-keep public class com.coloros.shield.AppBlockerService { *; }
-keep public class com.coloros.shield.OverlayBlocker { *; }
-keep public class com.coloros.shield.ShieldTileService { *; }
