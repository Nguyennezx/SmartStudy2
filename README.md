# SmartStudy

Ứng dụng Android hỗ trợ học tập, viết bằng Java và giao diện XML.

## Hiện có

- **Hôm nay** hiển thị buổi học tiếp theo, lịch còn lại trong ngày và kỳ thi sắp tới. Chạm vào thẻ để xem chi tiết.
- **Lịch học** hiển thị theo ngày hoặc tuần, với thẻ theo màu môn. Có thể thêm, sửa hoặc xóa lịch lặp và đổi ngày giờ, hủy hoặc khôi phục riêng từng buổi.
- **Lịch thi** nằm trong tab Lịch học. Có thể thêm, sửa, hủy, khôi phục hoặc xóa lịch thi. Ứng dụng cảnh báo và chặn lưu khi lịch học và lịch thi trùng giờ.
- **Nhắc giờ học và giờ thi** dùng thông báo Android. Tab Lịch học có hướng dẫn cấp quyền nhắc lịch.
- **Môn học và học kỳ** được lưu trong SQLite. Có thể chọn màu, gán môn vào học kỳ, lọc danh sách, lưu trữ và khôi phục môn. Khi thêm lịch, người dùng có thể tạo môn ngay trong luồng nhập và lưu cả hai cùng nhau.
- **Quét ảnh TKB (AI)** hỗ trợ chụp ảnh hoặc chọn ảnh có sẵn. Sau khi máy chủ phân tích ảnh, người dùng có thể mở từng buổi trong danh sách để đối chiếu, chỉnh form và lưu. Tính năng cần kết nối mạng và địa chỉ máy chủ đã cấu hình.

Trên nhánh `hai`, **Học tập**, **Thiết bị** và **Thống kê** đang là giao diện khung. Hai biểu tượng thông báo và hồ sơ ở đầu màn hình chưa mở chức năng riêng.

Hướng dẫn sử dụng và kiểm thử

- [Quản lý môn học](docs/nguoi2-monhoc.md)
- [Thêm và quản lý lịch học](docs/nguoi2-lichhoc.md)
- [Cấp quyền và thử nhắc giờ học](docs/nguoi2-nhaclich.md)
- [Quy trình kiểm tra bản nháp từ ảnh TKB](docs/ban-nhap-nhap-lich.md)

## Chạy dự án

1. Mở thư mục dự án bằng Android Studio.
2. Dùng JDK 17 trở lên (đã build với JDK 21), cài Android SDK 36 và đồng bộ Gradle.
3. Chọn máy ảo hoặc thiết bị Android 8.1 (API 27) trở lên, rồi nhấn Run.

Build APK debug trên Windows:

```powershell
.\gradlew.bat :app:assembleDebug
```

APK được tạo tại `app/build/outputs/apk/debug/app-debug.apk`.

## Vị trí mã nguồn

- `app/src/main/java/com/example/smartstudy/main/MainActivity.java`: chuyển tab.
- `app/src/main/res/layout/view_app_header.xml`: header.
- `app/src/main/res/layout/fragment_*.xml`: giao diện từng màn hình.
- `app/src/main/res/drawable/ic_nav_*.xml`: icon navigation.
- `app/src/main/res/values/navigation_dimensions.xml`: kích thước icon dùng chung.

`local.properties`, cấu hình IDE, cache và kết quả build không được đưa vào Git.
