# Sen battery

Widget thuần đen trắng (2 màu `#000000` / `#FFFFFF`) cho Samsung One UI và Android 8.0 trở lên. Hiển thị mức pin **tai trái**, **tai phải** và **hộp sạc** của **Sennheiser MOMENTUM True Wireless 3**, kèm nút thu nhỏ ứng dụng (`—`) và cảnh báo cần sạc tùy chỉnh ngưỡng.

## Cài và sử dụng

1. Mở [GitHub Releases](https://github.com/v1ctor2310/batterystatus_sennheiser/releases) trên điện thoại và tải tệp `Sen-battery.apk`. Khi Android hỏi, cho phép trình duyệt hoặc trình quản lý tệp cài APK này.
2. Ghép đôi TW3 trong cài đặt Bluetooth của điện thoại. Mở **Sen battery → Chọn tai nghe**, cấp quyền **Thiết bị ở gần** nếu được hỏi và chọn đúng TW3.
3. Chọn **Đọc lại pin** (hoặc mở lại app khi Bluetooth đang bật). Mỗi ô hiển thị số riêng khi tai nghe cung cấp dữ liệu; dấu **—** nghĩa là bộ phận đó chưa báo pin (vd: một bên tai đang nằm ngủ trong hộp). Khi cất tai nghe vào hộp đóng nắp hoặc tắt Bluetooth, widget giữ lại mức pin gần nhất kèm trạng thái (`Chưa kết nối` / `Bluetooth tắt`) và mốc thời gian đọc.
4. Chọn **Thêm widget** hoặc nhấn giữ màn hình chính Samsung, chọn **Widget → Sen battery**. Chạm widget để mở app, hoặc bấm nút **—** ở góc phải trên để thu nhỏ app nhanh xuống nền.
5. Bật **Theo dõi nền** để tiếp tục đọc định kỳ và nhận thông báo khi rời app. Có thể chỉnh ngưỡng từ **1% đến 100%** bằng thanh kéo hoặc nút **`-` / `+`**. Mặc định **29%** sẽ báo cần sạc, **30%** chưa báo.

Ứng dụng tự đọc lại ngay khi tai nghe kết nối Bluetooth (`ACL_CONNECTED`) hoặc khi bật lại Bluetooth, và lập lịch bằng `AlarmManager` (`ELAPSED_REALTIME_WAKEUP`) mỗi 5 phút để không bị dừng khi khóa màn hình Samsung. Mỗi bộ phận được cảnh báo một lần trong đợt pin yếu; khi có số đo mới bằng hoặc cao hơn ngưỡng, cảnh báo cho bộ phận đó tự đặt lại.

## Khả năng tương thích & lưu ý Samsung One UI

Sen battery sử dụng kết nối Bluetooth Classic (RFCOMM SPP, fallback insecure RFCOMM cho thiết bị đã ghép đôi) đến dịch vụ GAIA v3 của Sennheiser và đọc lệnh `Battery_GetBatteryLevels` (`0x0603`) theo thứ tự trái, phải, hộp. Tài liệu cộng đồng ghi nhận giao thức này trên TW3 từ firmware **2.11.26**. Pin hộp là trường tùy chọn; với tai nghe, byte `0` hoặc `255` biểu thị tai đó chưa báo pin; với hộp, `0%` là số đo hợp lệ. Phản hồi chỉ có một số pin chung sẽ bị từ chối thay vì gán nhầm. [Tài liệu giao thức TW3](https://github.com/xndbogdan/sennheiser-control/blob/f96ff516bde7d6cf13e09cb5c8f146e353f2b321/PROTOCOL.md)

- Nếu đọc thất bại: mở hộp để đánh thức tai nghe, kiểm tra kết nối Bluetooth và thử đóng **Sennheiser Smart Control** nếu ứng dụng đó đang giữ kênh RFCOMM.
- Nếu Android chặn cảnh báo: kiểm tra quyền thông báo của ứng dụng và kênh **Cảnh báo cần sạc** (hoặc bấm nút **Bật thông báo cảnh báo** ngay trong app).
- Nếu One UI hạn chế chạy nền sau khi khóa màn hình: vào **Cài đặt → Ứng dụng → Sen battery → Pin → Không hạn chế** (app cũng tự hiện nút mở cài đặt pin nếu phát hiện bị hạn chế nền) và kiểm tra mục **Giới hạn sử dụng dưới nền**.

Ứng dụng lưu cài đặt và số pin cục bộ trên điện thoại; APK không yêu cầu quyền Internet hay vị trí.

## Build và kiểm thử

Dùng JDK 17, Android SDK 35 và Build Tools 35.0.0. Từ thư mục gốc chạy:

```sh
./scripts/test-policy.sh
./scripts/test-gaia.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

Để chạy kiểm thử instrumentation trên máy ảo Android 15 (API 35) mới, build thêm `:app:assembleDebugAndroidTest` rồi chạy `./scripts/test-device.sh emulator-5554`.

### Phát hành APK trên GitHub Releases

- Đẩy tag `v*` (ví dụ `v1.0.0`) để GitHub Actions build release, ký APK và tự động publish **`Sen-battery.apk`** kèm `Sen-battery.apk.sha256` lên trang **Releases**.
- Để các bản nâng cấp về sau giữ cùng chữ ký cài đè trực tiếp không cần gỡ app, có thể cấu hình GitHub Secrets `SEN_KEYSTORE_BASE64`, `SEN_KEYSTORE_PASSWORD`, `SEN_KEY_ALIAS`, `SEN_KEY_PASSWORD`. Nếu chưa cấu hình secrets, CI sẽ tự ký bằng khóa phát hành tự động để mọi người vẫn tải và cài đặt được ngay.
