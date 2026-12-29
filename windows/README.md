# ColorOS Shield — Windows Companion (.NET 8)

Phần lõi C# (.NET 8) không dùng thư viện NuGet ngoài, dùng chung **đúng 100% file sao lưu JSON v2 của app Android** (`shared/SCHEMA.md`).

## Build trên Windows
Cần cài [.NET 8 SDK](https://dotnet.microsoft.com/download/dotnet/8.0). Mở PowerShell tại thư mục `windows/`:

```powershell
dotnet build ShieldApp\ShieldApp.csproj -c Release
```

## Quy trình dùng nhanh
1. **Nhập JSON từ Android:**
   ```powershell
   .\ShieldApp\bin\Release\net8.0\ShieldApp.exe --import ..\shared\sample-backup.json
   ```
2. **Xem trạng thái:**
   ```powershell
   .\ShieldApp\bin\Release\net8.0\ShieldApp.exe --status
   ```
3. **Chặn web cấp hệ thống + app `.exe` (PowerShell Run as Administrator):**
   - Copy `windows-apps.sample.json` thành `%ProgramData%\ColorOSShield\windows-apps.json` rồi chỉnh danh sách `.exe`.
   - Chạy `--disable-doh` để trình duyệt không bỏ qua file `hosts` qua Secure DNS.
   - Chạy `--daemon` để tự cập nhật file `hosts` và đóng app `.exe` mỗi 5 giây.
4. **Nối Extension Chrome/Edge/Brave:**
   - Load unpacked thư mục `extension/`, lấy **Extension ID**.
   - Chạy:
     ```powershell
     .\ShieldApp\bin\Release\net8.0\ShieldApp.exe --register-native-host <EXTENSION_ID>
     ```

> **Lưu ý:** Chặn đường dẫn con (`/shorts`, `/reel`) do Extension xử lý; `HostsBlocker` tự động bỏ qua các luật có `/` để không chặn nhầm toàn bộ `youtube.com`.
