# ColorOS Shield v3.0 (ScreenZen Edition)

Ứng dụng Android Native (Kotlin, minSdk 26, targetSdk 34, compileSdk 35) chặn ứng dụng gây xao nhãng trên Oppo / ColorOS 16 — không cần ADB, Device Owner hay Shizuku.

## Tính năng chính
- **Bắt đa cửa sổ ColorOS 16**: Toàn màn hình, Flexible Window, Mini Window, Smart Sidebar, chia đôi màn hình, Dual Apps và PiP (fallback khi `window.root == null`).
- **Chống chớp tắt Overlay**: Bỏ qua sự kiện từ chính `com.coloros.shield`, không tự ẩn Overlay khi quét thiếu, chỉ gọi `GLOBAL_ACTION_HOME` rồi mới ẩn sau 400ms, debounce 180ms.
- **Tạm dừng tỉnh thức kiểu ScreenZen**: Đếm ngược hít thở tăng dần theo số lần mở trong ngày (tối đa 60 giây) kèm câu nhắc tự chủ.
- **Đặt số phút mỗi lần mở (tự khóa lại khi hết giờ)**: Chọn nhanh `1p / 3p / 5p / 10p / 15p` hoặc nhập tay số phút; khi hết giờ `AppBlockerService` tự bật lại lớp phủ ngay lập tức.
- **Giới hạn & chế độ nghiêm ngặt**: Giới hạn số lần mở/ngày, tổng phút/app/ngày, Chế độ chặn cứng, Lịch tập trung (hỗ trợ qua đêm `22:00–06:00`) có tùy chọn khóa cứng trong khung giờ.
- **Thống kê & điều khiển nhanh**: Số lần tự chủ (turn-back), chuỗi kỷ luật (streak), thẻ phiên mở tạm kèm nút **Khóa ngay**, Tạm nghỉ 15 phút và **Quick Settings Tile**.

## Build APK bằng Android Studio
1. Mở thư mục dự án đã giải nén trong Android Studio (JDK 17).
2. Chờ Gradle Sync hoàn tất.
3. Chọn **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Lấy file tại `app/build/outputs/apk/debug/app-debug.apk` và cài lên máy Oppo.

## Cấp quyền trên ColorOS 16
1. Cài đặt → Ứng dụng → Quản lý ứng dụng → **ColorOS Shield** → menu 3 chấm → **Cho phép cài đặt bị hạn chế (Allow restricted settings)**.
2. Mở app → tab **Tổng quan** → cấp **Dịch vụ Trợ năng** và **Hiển thị trên ứng dụng khác**.
3. Bật **Không tối ưu pin** và **Tự khởi chạy (Auto-Launch)** để ColorOS không đóng nền khi hết giờ phiên mở tạm.
