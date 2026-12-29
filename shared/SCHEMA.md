# ColorOS Shield — Đặc tả cấu hình JSON dùng chung (v2)

Tài liệu này mô tả chính xác định dạng file sao lưu JSON xuất ra từ app Android (`PrefsManager.exportBackupJson()`), để **App Windows** và **Extension trình duyệt (Chrome/Edge/Brave/Cốc Cốc/Opera)** dùng chung trực tiếp mà không cần sửa lại app Android.

---

## 1. Cấu trúc gốc (Top-level JSON)

```json
{
  "app": "ColorOS Shield",
  "backupVersion": 2,
  "exportedAtMs": 1766950000000,
  "blockingEnabled": true,
  "appGroupsJson": "[{ ... }]"
}
```

> **Quan trọng:** Trường `appGroupsJson` trong bản sao lưu Android là **chuỗi JSON (stringified JSON array)**, không phải mảng trực tiếp. Bộ đọc trên Windows/Extension cần hỗ trợ cả:
> 1. Full backup Android (`root.appGroupsJson` là string JSON)
> 2. Mảng JSON trực tiếp (`[ ... ]`) hoặc object `{ "groups": [ ... ] }` để dễ test nhanh.

---

## 2. Cấu trúc mỗi `AppGroup`

```json
{
  "id": "social",
  "name": "Mạng xã hội",
  "colorKey": "coral",
  "enabled": true,
  "packages": ["com.facebook.katana"],
  "rules": {
    "mode": "mindful",
    "basePause": 5,
    "extraPause": 3,
    "maxSessionMin": 15,
    "maxDailyOpens": 5,
    "maxDailyMinutes": 30,
    "cooldownMin": 0
  },
  "schedule": {
    "enabled": true,
    "strict": false,
    "outsideAction": "allow",
    "startHour": 8,
    "startMinute": 0,
    "endHour": 22,
    "endMinute": 0,
    "days": [2, 3, 4, 5, 6, 7, 1],
    "windows": [
      {
        "id": "win_social_0",
        "startHour": 8,
        "startMinute": 0,
        "endHour": 22,
        "endMinute": 0,
        "strict": false,
        "action": "mindful",
        "enabled": true,
        "label": "Giờ làm việc",
        "days": [2, 3, 4, 5, 6, 7, 1]
      }
    ]
  },
  "friction": {
    "level": "medium",
    "waitSec": 15,
    "math": false,
    "phrase": true,
    "reason": true,
    "minReasonLen": 15,
    "confirm": true,
    "confirmWaitSec": 5,
    "lockStrict": true
  },
  "pausedUntilMs": 0,
  "detoxUntilMs": 0,
  "blockedWebRules": ["reddit.com", "x.com"],
  "contentRules": {
    "blockYoutubeShorts": false,
    "blockFacebookReels": false,
    "blockInstagramReels": false,
    "blockZaloVideo": false,
    "blockShopeeVideo": false,
    "blockWebFacebook": false,
    "blockWebInstagram": false,
    "blockWebTiktok": false,
    "blockWebYoutubeShorts": false,
    "action": "back"
  }
}
```

### Quy ước bắt buộc (để logic giống hệt Android)

1. **Đánh số thứ trong tuần (`days`):** Theo `java.util.Calendar`:
   - `1` = Chủ nhật (Sunday)
   - `2` = Thứ 2 (Monday)
   - `3` = Thứ 3 (Tuesday)
   - `4` = Thứ 4 (Wednesday)
   - `5` = Thứ 5 (Thursday)
   - `6` = Thứ 6 (Friday)
   - `7` = Thứ 7 (Saturday)
   - **Quy đổi JS/C#:** `calendarDay = jsGetDay() + 1` (với C# `DayOfWeek`: `(int)date.DayOfWeek + 1`).

2. **Xử lý khung giờ qua đêm (`startMinutes > endMinutes`, vd `22:00 → 07:00`):**
   - Đang hiệu lực nếu `(nowMinutes >= startMinutes && today in days) || (nowMinutes < endMinutes && yesterday in days)`.
   - Nếu `startMinutes == endMinutes`: coi là cả ngày `today in days` (1440 phút).

3. **Chồng khung giờ (`resolveActionAt`):**
   - Nếu `schedule.enabled == false`: trả về `strict` nếu `rules.mode == "strict"`, ngược lại `mindful`.
   - Nếu trùng nhiều khung: **khung ngắn hơn thắng** (ví dụ nghỉ trưa `12:00–13:00` lồng trong `08:00–17:00`).
   - Nếu cùng thời lượng: ưu tiên mức chặt hơn (`strict > mindful > allow`).
   - Nếu không trúng khung nào: trả về `schedule.outsideAction`.

4. **Thứ tự ưu tiên khi 1 web / video ngắn khớp nhiều nhóm:**
   - `Detox` (`detoxUntilMs > nowMs`) → hạng `3` (kể cả khi `enabled == false` hoặc đang `pausedUntilMs`).
   - Nhóm tắt (`!enabled`) hoặc tạm nghỉ (`pausedUntilMs > nowMs`) → bỏ qua.
   - `strict` → hạng `2`.
   - `mindful` → hạng `1`.
   - `allow` → bỏ qua.
   - Bằng hạng → ưu tiên nhóm có điểm nghiêm ngặt cao hơn (hoặc `action == "overlay"` / số quy tắc chặt hơn).

5. **Hành động `contentRules.action`:**
   - `"back"`: **Tự bấm Back / quay về trang chủ / đóng tab video ngắn** — **luôn tôn trọng kể cả khi đang trong giờ khóa cứng / Detox** (không tự ép sang màn che).
   - `"overlay"`: Hiện trang/màn che thông báo bị chặn kèm tên nhóm và lý do.

6. **Ánh xạ ứng dụng giữa Android và Windows:**
   - Trường `packages` giữ nguyên tên gói Android (`com.facebook.katana`, ...) để khi xuất/nhập JSON qua lại không bị mất dữ liệu.
   - Bản Windows lưu danh sách `.exe` trong file riêng **`windows-apps.json`** theo dạng `{ "<groupId>": ["Discord.exe", "steam.exe"] }`.

7. **Bí danh tên miền `facebook.com`:**
   - Luật `facebook.com` (và cờ `blockWebFacebook`) khớp cả `facebook.com`, `fb.com`, `fb.watch` và mọi subdomain (`m.facebook.com`, `www.facebook.com`, ...).
   - Luật có đường dẫn con (vd: `youtube.com/shorts`) chỉ khớp khi `path == "/shorts"` hoặc `path.startsWith("/shorts/")`.

---

## 3. Giao thức Native Messaging (Windows ↔ Extension)

- Tên host: `com.coloros.shield.host`
- Khung dữ liệu chuẩn Chrome/Edge: 4 byte `uint32` little-endian (độ dài) + UTF-8 JSON.
- Yêu cầu từ Extension:
  ```json
  { "type": "get_state" }
  ```
- Phản hồi từ Windows Host:
  ```json
  {
    "ok": true,
    "source": "windows_host",
    "blockingEnabled": true,
    "nowMs": 1766950000000,
    "groups": [ ... ]
  }
  ```
- Nếu Windows Host chưa cài, Extension tự động chuyển về chế độ độc lập (dùng file JSON đã nhập vào `chrome.storage.local`).
