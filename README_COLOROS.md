# ColorOS Shield — Hướng dẫn Build APK & Cài đặt trên Oppo (ColorOS 16)

## 1. Xuất file app-debug.apk

### Cách 1: Android Studio (Khuyên dùng)
1. Giải nén thư mục dự án và mở bằng **Android Studio** (**File -> Open**).
2. Chờ Gradle Sync hoàn tất (JDK 17).
3. Vào **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
4. Lấy file tại: `app/build/outputs/apk/debug/app-debug.apk`.

### Cách 2: Dòng lệnh (khi đã có Gradle Wrapper hoặc Gradle 8.7+)
```bash
gradle assembleDebug
```

## 2. Cài đặt và cấp quyền trên Oppo ColorOS 16

1. Cài file `app-debug.apk` trực tiếp trên điện thoại Oppo.
2. **Mở khóa Cài đặt bị hạn chế (Allow restricted settings)** — bắt buộc với APK cài ngoài từ Android 13+:
   - Vào **Cài đặt -> Ứng dụng -> Quản lý ứng dụng -> ColorOS Shield**.
   - Nhấn dấu **⋮** (góc trên bên phải) -> chọn **Cho phép cài đặt bị hạn chế (Allow restricted settings)** và xác nhận vân tay / mật khẩu máy.
3. Mở **ColorOS Shield** và cấp 2 quyền:
   - **Trợ năng (Accessibility)** -> chọn **Ứng dụng đã tải xuống -> ColorOS Shield -> Bật**.
   - **Hiển thị trên ứng dụng khác (Display over other apps)** -> tìm **ColorOS Shield -> Cho phép**.
4. **Tối ưu chạy nền trên ColorOS 16**:
   - **Cài đặt -> Ứng dụng -> Quản lý ứng dụng -> ColorOS Shield -> Mức sử dụng pin**:
     - Bật **Cho phép hoạt động nền (Allow background activity)** / chọn **Không tối ưu (Don't optimize)**.
     - Bật **Cho phép tự khởi chạy (Allow auto-launch)**.
   - Mở màn hình Đa nhiệm (Recents), nhấn dấu **⋮** trên thẻ **ColorOS Shield** -> chọn **Khóa (Lock)**.
