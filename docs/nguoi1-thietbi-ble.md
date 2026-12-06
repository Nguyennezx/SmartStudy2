# Thiết bị BLE SmartStudy

## Kết nối

- Android 12 trở lên: xin quyền Nearby devices (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`). App không suy ra vị trí từ BLE.
- Android 8.1–11: quyền Bluetooth cũ, quyền vị trí chính xác khi chạy và yêu cầu bật dịch vụ Vị trí để quét.
- Bấm Kết nối đai, cấp quyền và bật Bluetooth nếu cần. Quét tối đa 12 giây, hiển thị các thiết bị BLE connectable, kể cả thiết bị chưa phát tên. Không phải danh sách Bluetooth Classic.
- Ưu tiên thiết bị có tên `SmartStudy-BLE` hoặc quảng bá service UART bên dưới; vẫn cho người dùng chọn các thiết bị BLE khác. Thiết bị được phân biệt bằng phần cuối địa chỉ Bluetooth.
- Sau khi chọn, dừng quét, kết nối GATT, tìm service/characteristics, bật notify tại TX và ghi CCCD. Chỉ chuyển sang sẵn sàng sau khi CCCD được ghi thành công. Không có service hoặc quyền tương ứng sẽ hiện lỗi.
- Ngắt kết nối hoặc hủy quét bằng cùng nút. Có thể quét lại sau lỗi. Không kết nối tự động với thiết bị lạ chỉ vì có tên tương tự.

## Giao thức đã được người phụ trách firmware xác nhận

| Vai trò | UUID |
| --- | --- |
| Service | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` |
| RX: app gửi lệnh | `6e400002-b5a3-f393-e0a9-e50e24dcca9e` |
| TX: app nhận notify | `6e400003-b5a3-f393-e0a9-e50e24dcca9e` |

Các gói notify chứa byte UTF-8. `BleLineDecoder` giữ byte đến LF (`0A`), hỗ trợ ký tự UTF-8 bị chia giữa hai gói và nhiều dòng trong cùng gói. Hỗ trợ CRLF; không coi hai ký tự `\\n` là LF. Dòng quá 8192 byte hoặc sai UTF-8 bị bỏ; bộ đệm được xóa khi đổi kết nối.

Ví dụ định dạng, không phải dữ liệu đo thực tế:

```text
Lung tren:  2.3° | Lung duoi:  1.1° | [AI:ngoi_thang,97%] | [CSV:2.3,1.1,0.5,-0.2,0.010,0.020,0.999,-0.010,0.015,0.998,0.025]
```

Dòng kết thúc bằng LF. CSV phải có đúng 11 trường: `pitch1,pitch2,roll1,roll2,d1.x,d1.y,d1.z,d2.x,d2.y,d2.z,motion`. Tất cả trường phải là số hữu hạn; góc trong ±180°, độ tin cậy AI trong 0–100%. App dùng CSV làm nguồn góc, không trích các số rời trong phần mô tả.

Nhãn AI: `ngoi_thang`, `gu_nhe`, `gu_nang`, `nghieng_trai`, `nghieng_phai`. Nhãn lạ không được xem là ngồi thẳng. `[CHUYEN DONG: TAM DUNG]` chuyển sang trạng thái tạm dừng đánh giá, không hiển thị kết luận ngồi thẳng trong khi đang di chuyển. Cả hai góc vẫn được hiển thị để quan sát.

Hiệu chuẩn gửi đúng hai byte `63 0A` (`c` + LF). App ưu tiên write có phản hồi nếu RX hỗ trợ, nếu không dùng write không phản hồi. UI phân biệt đang gửi, đã gửi, firmware xác nhận `[NHAN CALIB]`, và chưa được xác nhận sau 8 giây. Phản hồi GATT thành công chưa được coi là firmware đã thực hiện hiệu chuẩn. Chỉ bấm nút khi người đeo đã ngồi thẳng và giữ yên.

## Vòng đời và giới hạn

- Các thao tác GATT thực hiện tuần tự; timeout kết nối/service/CCCD/write đóng GATT để có thể thử lại. Callback từ kết nối cũ bị bỏ bằng mã lượt kết nối.
- Mất kết nối, tắt Bluetooth hoặc thu hồi quyền xóa mẫu đang hiển thị. Sau 5 giây không có mẫu hợp lệ, app hiện chưa có dữ liệu mới, không tiếp tục dùng góc cũ.
- Đổi tab vẫn giữ BLE khi app ở phía trước; cấu hình Activity được tạo lại giữ client trong ViewModel. Khi app ra nền, ngắt BLE. Chưa có foreground service cho theo dõi nền.
- Hình nhìn ngang chỉ thể hiện pitch lưng trên và giới hạn minh họa −30° đến +60°. Số góc thật không bị cắt; góc lưng dưới và kết quả trái/phải hiển thị riêng. Chưa mô phỏng khớp lưng hai đoạn hoặc góc roll bằng hoạt ảnh.
- Hình người chuyển tiếp theo nhịp vẽ màn hình với thời gian đáp ứng 60ms, luôn hướng tới góc mới nhất thay vì xếp hàng hoạt ảnh. Số đo và AI giữ nguyên dữ liệu firmware. Khi có cờ chuyển động, chỉ tạm dừng đánh giá và đổi màu trung tính; hình vẫn nghiêng theo góc, không bật về thẳng. Hoạt ảnh tự dừng khi ổn định hoặc view không hiển thị. Chỉ cập nhật UI BLE sau dòng hoàn chỉnh; nhãn không đổi và dữ liệu thô đang ẩn không được ghi lại mỗi gói.
- Mô phỏng độc lập với BLE, không ghi DB. Kết nối thật không dùng ngưỡng hoặc mốc của mô phỏng để sửa dữ liệu firmware.
- Không lưu tư thế vào SQLite, không tự cập nhật `study_sessions` hoặc phát cảnh báo.

## Kiểm tra

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --offline
```

13 unit test mới kiểm tra mọi vị trí chia byte UTF-8, gói 20 byte, nhiều dòng, CRLF, reset kết nối, dòng quá dài, UTF-8 lỗi, thứ tự CSV, nhãn AI, cờ chuyển động và dữ liệu không hữu hạn/ngoài miền. Các test của phần lịch học vẫn được chạy cùng.

6 test `PoseSmootherTest` kiểm tra chuyển tiếp giữa mẫu thưa, đổi hướng khi đang chuyển động, tính độc lập với tần số quét màn hình và xóa góc cũ khi mất dữ liệu. 2 test Android `PostureViewTest` so sánh kết quả vẽ để ngăn lỗi bật về thẳng khi tạm dừng đánh giá hoặc giữ góc cũ khi ngắt kết nối.

Thử thiết bị thật: cấp quyền → quét → chọn đúng đai → chờ dữ liệu → nghiêng cảm biến và so sánh hai góc/AI → giữ yên rồi hiệu chuẩn → tắt nguồn đai và kiểm tra mẫu bị xóa → kết nối lại. Dùng “Xem dữ liệu nhận từ đai” để kiểm tra dòng firmware. Nếu thấy thiết bị khác nhưng không có SmartStudy-BLE, kiểm tra firmware đang phát quảng bá BLE và chưa nối với app khác; UUID dịch vụ không phải địa chỉ MAC để nhập trực tiếp.

Tài liệu Android đã đối chiếu: [quyền Bluetooth](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions), [truyền dữ liệu GATT](https://developer.android.com/develop/connectivity/bluetooth/ble/transfer-ble-data).
