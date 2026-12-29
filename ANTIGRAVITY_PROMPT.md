# Hướng dẫn & Prompt cho Google Antigravity (tiết kiệm tối đa token)

Toàn bộ cấu trúc nền đã được tạo sẵn trong repo này — **KHÔNG sửa thư mục gốc dự án Android (`app/`, `build.gradle.kts`, `settings.gradle.kts`, `gradle/`).**

## Đã làm sẵn (khỏi tốn token viết lại)
- `shared/SCHEMA.md` — đặc tả chính xác JSON backup v2 của Android (`appGroupsJson` dạng chuỗi, `days` theo `java.util.Calendar` `1=CN..7=T7`, ưu tiên `Detox > strict > mindful > allow`, tôn trọng `contentRules.action = "back" | "overlay"` kể cả trong giờ khóa cứng).
- `shared/sample-backup.json` — file JSON mẫu hợp lệ để test cả 3 nền tảng.
- `extension/` — Extension Manifest V3 hoàn chỉnh (không cần npm/build): `manifest.json`, `rules-engine.js`, `background.js`, `content.js`, `blocked.*`, `popup.*`.
- `windows/` — App Windows .NET 8 không dùng NuGet ngoài:
  - `ShieldCore/` (`Models.cs`, `ScheduleEngine.cs`, `BackupStore.cs`, `HostsBlocker.cs`, `ProcessWatcher.cs`, `WindowsPolicyHelper.cs`, `NativeMessagingHost.cs`)
  - `ShieldApp/` (`Program.cs` hỗ trợ `--import`, `--status`, `--sync-hosts`, `--daemon`, `--register-native-host`, `--disable-doh`, `--native-host`)

---

## Prompt dán thẳng vào Google Antigravity

```text
This repository already contains an Android app at the root (DO NOT touch app/, build.gradle.kts, settings.gradle.kts, or gradle/) plus pre-built companion folders:
- shared/SCHEMA.md and shared/sample-backup.json
- extension/ (complete Manifest V3 Chrome/Edge/Brave/Coc Coc extension, zero build)
- windows/ (complete .NET 8 C# solution ShieldCore + ShieldApp, zero NuGet deps)

Please do ONLY these remaining Windows tasks concisely without rewriting existing files unless fixing a real compile/runtime error:
1. Build windows/ShieldApp/ShieldApp.csproj in Release mode and fix any compiler warnings/errors.
2. Verify ShieldApp.exe --import shared/sample-backup.json and ShieldApp.exe --status work properly.
3. Add a lightweight Windows GUI / system tray wrapper (WinForms or WPF, matching the Shield teal theme) OR a clean PowerShell install script to:
   - import/watch the Android backup JSON file,
   - edit windows-apps.json (.exe list per groupId),
   - register a Windows Scheduled Task / Service running ShieldApp.exe --daemon with highest privileges (auto-restart on failure),
   - optionally enable Browser Policy to force-install/lock the extension and disable Secure DNS (DoH).
4. Load and smoke-test extension/ in Chrome/Edge against shared/sample-backup.json (YouTube Shorts hidden & redirected per action="back", blocked domain redirects per action="back" or "overlay", Native Messaging com.coloros.shield.host connects to ShieldApp.exe --native-host).
5. Add unit tests for ShieldCore (ScheduleEngine overnight windows, Calendar day 1..7 mapping, Detox/strict priority, hosts-file domain filtering skipping paths like youtube.com/shorts).
```
