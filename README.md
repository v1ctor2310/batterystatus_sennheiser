# Sen battery

Widget đen trắng cho Samsung và các máy Android 8.0 trở lên. Ba ô hiển thị mức pin tai trái, tai phải và hộp sạc của **Sennheiser MOMENTUM True Wireless 3**. Chạm widget để mở ứng dụng.

## Cài và sử dụng

1. Mở [GitHub Releases](https://github.com/v1ctor2310/batterystatus_sennheiser/releases) trên điện thoại và tải tệp `Sen-battery.apk`. Khi Android hỏi, cho phép trình duyệt hoặc trình quản lý tệp cài APK này.
2. Ghép đôi TW3 trong cài đặt Bluetooth của điện thoại. Mở **Sen battery → Chọn tai nghe**, cấp quyền **Thiết bị ở gần** nếu được hỏi và chọn đúng TW3.
3. Chọn **Đọc lại pin**. Mỗi ô có số riêng khi tai nghe cung cấp dữ liệu. Dấu **—** nghĩa là chưa có số hợp lệ cho bộ phận đó. Thời điểm đọc giúp nhận biết số cũ.
4. Chọn **Thêm widget** hoặc nhấn giữ màn hình chính Samsung, chọn **Widget → Sen battery**.
5. Bật **Theo dõi nền** để tiếp tục đọc sau khi rời app. Khi được hỏi, cấp quyền thông báo. Có thể đổi ngưỡng từ 1% đến 100%. Mặc định 29% sẽ báo cần sạc, 30% chưa báo.

Ứng dụng đọc ngay khi bạn yêu cầu và khoảng năm phút một lần khi bật theo dõi. Android hiển thị thông báo dịch vụ khi theo dõi nền hoạt động. Mỗi bộ phận được cảnh báo một lần trong đợt pin yếu. Khi có số đo mới bằng hoặc cao hơn ngưỡng, cảnh báo cho bộ phận đó được đặt lại. Mất kết nối không làm phát sinh cảnh báo pin 0%. Để ngừng đọc định kỳ, tắt **Theo dõi nền**.

## Khả năng tương thích

Sen battery sử dụng kết nối Bluetooth Classic đến thiết bị đã ghép đôi, gửi lệnh đọc pin GAIA và xử lý các giá trị theo thứ tự trái, phải, hộp. Tài liệu cộng đồng ghi nhận giao thức này trên TW3 từ firmware **2.11.26**. Pin hộp là trường tùy chọn. Với tai nghe, byte 0 hoặc 255 biểu thị tai đó chưa báo pin. Với hộp, 0% là số đo hợp lệ. Phản hồi chỉ có một số pin chung sẽ để trống cả ba ô. [Tài liệu giao thức TW3](https://github.com/xndbogdan/sennheiser-control/blob/f96ff516bde7d6cf13e09cb5c8f146e353f2b321/PROTOCOL.md)

Nếu đọc thất bại, mở hộp, đánh thức tai nghe, kiểm tra kết nối Bluetooth và thử đóng Smart Control nếu ứng dụng đó đang giữ kết nối. Nếu Android chặn cảnh báo, kiểm tra cả quyền thông báo của ứng dụng lẫn kênh **Cảnh báo cần sạc**. Nếu One UI dừng cập nhật sau khi khóa màn hình, kiểm tra mục **Giới hạn sử dụng dưới nền** trong phần cài đặt pin và mở lại Sen battery. Cách đặt tên mục cài đặt có thể khác theo phiên bản One UI.

Ứng dụng lưu cài đặt và số pin trong bộ nhớ riêng trên điện thoại. APK không yêu cầu quyền Internet hoặc vị trí.

## Build và kiểm thử

Dùng JDK 17, Android SDK 35 và Build Tools 35.0.0. Từ thư mục gốc chạy:

```sh
./scripts/test-policy.sh
./scripts/test-gaia.sh
./gradlew :app:lintDebug :app:assembleDebug :app:assembleRelease
```

Để chạy kiểm thử trên một máy ảo Android 15 (API 35) mới, build thêm `:app:assembleDebugAndroidTest` rồi chạy `./scripts/test-device.sh emulator-5554` với serial của máy ảo. Bộ kiểm thử mở app, tương tác với hộp thoại quyền của Android, gắn widget vào AppWidgetHost, đọc nội dung thông báo hệ thống và kiểm tra dịch vụ khi tắt Bluetooth.

APK debug nằm ở `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions chạy kiểm thử và build. Tag `v*` cung cấp bản release chưa ký cho người duy trì. Workflow cũng hỗ trợ ký và đăng APK với khóa phát hành do người duy trì cấu hình trong GitHub Actions secrets. Khóa ký cần được sao lưu riêng để các bản sau có thể cập nhật đè lên bản đã cài.

## Đối chiếu trên Samsung và TW3

Các bài kiểm thử giao thức dùng khung dữ liệu mô phỏng. Để xác minh trên phần cứng, đối chiếu từng ô với Smart Control khi cả hai tai hoạt động, sau đó thử cất riêng từng tai, đóng/mở hộp và ngắt/kết nối lại Bluetooth. Chỉnh ngưỡng ngay trên mức pin đang đọc để thử cảnh báo, rồi khóa màn hình qua ít nhất hai chu kỳ đọc để kiểm tra cập nhật nền trên One UI.
