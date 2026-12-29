# ColorOS Shield v5.0 (Nhóm ứng dụng & Khóa ma sát)

Ứng dụng Android Native (Kotlin, minSdk 26, targetSdk 34, compileSdk 35) chặn ứng dụng gây xao nhãng trên Oppo / ColorOS 16 — không cần ADB, Device Owner hay Shizuku. Đồng bộ cấu hình JSON v2 sang **Windows Companion** và **Extension trình duyệt**.

## Tính năng chính
- **Bố cục khoa học 3 tab (`Tổng quan` · `Nhóm app` · `Bảo vệ`)**: Không đặt nút Tắt / Tạm nghỉ chình ình trên màn hình chính. Mọi thao tác tắt/tạm nghỉ được tách xuống **Khu vực nhạy cảm** ở cuối tab **Bảo vệ**.
- **Chia nhóm ứng dụng độc lập**: Tạo nhiều nhóm (`Mạng xã hội`, `Giải trí & Video`, `Mua sắm`, `Game đêm`, …) với màu riêng, chế độ `Nhắc nhở` hoặc `Chặn cứng`, giới hạn phút/lần và lịch giờ (hỗ trợ qua đêm `22:00–07:00`). Ứng dụng không thuộc nhóm nào luôn mở tự do.
- **Khóa ma sát (Friction Gate)**: Tắt bảo vệ, tạm nghỉ 15 phút, tắt nhóm đang bật, xóa nhóm có app hoặc hạ độ khó đều phải vượt qua đếm ngược + phép tính / gõ câu cam kết không dấu. Có tùy chọn khóa mọi thao tác tắt khi đang trong khung giờ **Chặn cứng**.
- **Quick Settings Tile thông minh**: Bật bảo vệ nhanh 1 chạm, nhưng khi muốn tạm nghỉ phải mở thẳng vào **Khóa ma sát**.
- **Bắt đa cửa sổ ColorOS 16 & chống chớp tắt Overlay**: Toàn màn hình, Flexible Window, Mini Window, Smart Sidebar, chia đôi màn hình, Dual Apps và PiP (fallback khi `window.root == null`). Bỏ qua chính `com.coloros.shield`, không tự ẩn khi quét thiếu, `GLOBAL_ACTION_HOME` trước rồi mới ẩn sau 400ms, debounce 180ms.

## Thành phần đồng bộ đa nền tảng
- `shared/SCHEMA.md` & `shared/sample-backup.json`: Đặc tả JSON backup v2 dùng chung giữa Android, Windows và Extension.
- `windows/`: App Windows .NET 8 (`ShieldCore`, `ShieldApp`, `ShieldCore.Tests`, `install.ps1`) chặn tên miền qua file `hosts`, đóng app `.exe` theo nhóm và làm Native Messaging Host. Xem `windows/README.md`.
- `extension/`: Extension Manifest V3 (Chrome/Edge/Brave/Cốc Cốc) ẩn/chặn Shorts, Reels và trang web theo nhóm. Xem `extension/README.md`.

## Build APK bằng Android Studio
1. Mở thư mục dự án đã giải nén trong Android Studio (JDK 17).
2. Chờ Gradle Sync hoàn tất.
3. Chọn **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Lấy file tại `app/build/outputs/apk/debug/app-debug.apk` và cài lên máy Oppo.

## Cấp quyền trên ColorOS 16
1. Cài đặt → Ứng dụng → Quản lý ứng dụng → **ColorOS Shield** → menu 3 chấm → **Cho phép cài đặt bị hạn chế (Allow restricted settings)**.
2. Mở app → tab **Bảo vệ** → cấp **Dịch vụ Trợ năng** và **Hiển thị trên ứng dụng khác**.
3. Bật **Không tối ưu pin** và **Tự khởi chạy (Auto-Launch)** để ColorOS không đóng nền khi hết giờ phiên mở tạm.
