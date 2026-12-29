# ColorOS Shield Companion Extension (Manifest V3)

Chạy trực tiếp trên **Chrome, Edge, Brave, Cốc Cốc, Opera** — không cần build, không cần `npm install`.

## Dùng thử ngay (30 giây)
1. Mở `chrome://extensions` (hoặc `edge://extensions`).
2. Bật **Developer mode (Chế độ dành cho nhà phát triển)**.
3. Chọn **Load unpacked (Tải tiện ích đã giải nén)** và trỏ tới thư mục `extension/`.
4. Bấm vào biểu tượng tiện ích → **Nhập JSON Android** → chọn file sao lưu xuất từ app Android (hoặc `shared/sample-backup.json`).

## Nối với App Windows (tự động đồng bộ & chống tắt/gỡ)
- Copy **Extension ID** hiển thị trong `chrome://extensions`.
- Chạy `ShieldApp.exe --register-native-host <EXTENSION_ID>` (chi tiết trong `windows/README.md`).
- Extension sẽ tự lấy trạng thái mới nhất mỗi phút từ Windows host `com.coloros.shield.host`.

## Hành vi khi phát hiện Shorts / Reels / Web
- Tôn trọng **đúng** `contentRules.action` của nhóm thắng (`back` tự quay về trang chủ/lịch sử, `overlay` hiện trang che), **kể cả khi đang trong giờ khóa cứng / Detox**.
- Khi một nhóm đang Detox hoặc giờ khóa cứng, nút nhập JSON trong popup sẽ chặn ghi đè giống app Android.
