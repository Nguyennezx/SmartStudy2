# Thiết bị BLE SmartStudy

## Kết nối (Nordic UART Service)

- Android 12 trở lên: xin quyền Nearby devices (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`). App không suy ra vị trí từ BLE.
- Android 8.1–11: quyền Bluetooth cũ, quyền vị trí chính xác khi chạy và yêu cầu bật dịch vụ Vị trí để quét.
- Bấm Kết nối đai, cấp quyền và bật Bluetooth nếu cần. Quét tối đa 12 giây và **chỉ nhận/hiển thị thiết bị `SmartStudy-BLE`** (lọc theo tên chính xác `SmartStudy-BLE` hoặc quảng bá Service UUID `6e400001-b5a3-f393-e0a9-e50e24dcca9e`), bỏ qua các thiết bị Bluetooth khác ở xung quanh.
- Sau khi chọn, dừng quét, kết nối GATT, tìm service/characteristics, bật notify tại TX và ghi CCCD (`00002902-0000-1000-8000-00805f9b34fb`). Chỉ chuyển sang sẵn sàng sau khi CCCD được ghi thành công.
- Khi đã kết nối, `BleForegroundService` (`foregroundServiceType="connectedDevice"`) giữ phiên BLE sống khi ứng dụng ra nền hoặc tắt màn hình và hiện thông báo có nút Ngắt kết nối. Nếu app ra nền khi mới đang quét thì chỉ dừng quét để tiết kiệm pin.

## Giao thức BLE đã đồng bộ với firmware ESP32

| Tham số | Giá trị chính xác |
| --- | --- |
| Tên thiết bị | `SmartStudy-BLE` |
| Service UUID | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` |
| RX UUID (App → ESP32: WRITE / WRITE_NR) | `6e400002-b5a3-f393-e0a9-e50e24dcca9e` |
| TX UUID (ESP32 → App: NOTIFY / READ) | `6e400003-b5a3-f393-e0a9-e50e24dcca9e` |
| CCCD Descriptor | `00002902-0000-1000-8000-00805f9b34fb` |
| Tốc độ gửi | ~10 gói/giây (100 ms), bắt đầu sau khi kết nối 600 ms |

### Lệnh App → ESP32 (ghi vào RX)

| Lệnh | Chức năng |
| --- | --- |
| `c\n` (`63 0A`) | Lấy chuẩn mốc 0° tại tư thế đang ngồi (ESP32 bíp 1 tiếng và gửi `[AUTO-CALIB SUCCESS] ...`) |
| `r` (`72`) | Reset / xóa mốc chuẩn và tắt còi cảnh báo ngay |
| `d` (`64`) | Bật/tắt log debug gia tốc thô `[XYZ g]` mỗi giây |

### Định dạng dữ liệu ESP32 → App (nhận ở TX)

Firmware chia chuỗi thành mảnh 20 byte UTF-8 và kết thúc mỗi dòng bằng `\n` (`0A`). `BleLineDecoder` giữ byte đến LF, xử lý ký tự UTF-8 bị chia giữa hai gói và nhiều dòng trong cùng gói.

```text
Lung tren: 14.5° | Lung duoi:  5.2° | [AI:cui_truoc,98%] | [CSV:14.5,5.2,1.2,0.4,0.231,0.012,-0.045,0.088,0.005,-0.010,0.004]
```

- 11 giá trị CSV: `pitch1, pitch2, roll1, roll2, dx1, dy1, dz1, dx2, dy2, dz2, motion`.
- App tự tính độ cong cột sống: `spineBend = pitch1 - pitch2`.
- 5 nhãn AI cố định:
  - `ngoi_thang` — Ngồi thẳng (Tốt, xanh lá, không cảnh báo)
  - `cui_truoc` — Cúi người về phía trước (Xấu, đỏ, cảnh báo sau 4s; miễn trừ nếu cúi thẳng lưng)
  - `nghieng_trai` — Nghiêng trái (Xấu, cam, cảnh báo sau 4s)
  - `nghieng_phai` — Nghiêng phải (Xấu, cam, cảnh báo sau 4s)
  - `nga_sau` — Ngả người về phía sau (Trung tính, xanh tím, không cảnh báo)

### Chuỗi sự kiện/trạng thái đặc biệt

- `[BLE OK]` (`MPU1=... | MPU2=...`): hiển thị trạng thái kết nối & cảm biến.
- `[CALIB] Dang lay moc`: đang lấy chuẩn (`CALIBRATING`).
- `[AUTO-CALIB SUCCESS]`: lấy chuẩn 0° thành công (`READY`).
- `[CALIB ERROR]`: lấy chuẩn lỗi — nhắc kiểm tra dây cảm biến.
- `[NHAN CALIB]`: thiết bị chưa lấy chuẩn — nhắc ngồi thẳng và bấm Hiệu chuẩn.
- `[CHUYEN DONG: TAM DUNG]`: đang di chuyển/rung mạnh — tạm dừng đánh giá & đếm cảnh báo.
- `[REMINDER]`: đã ít chuyển động 45 phút — hiện thông báo nhắc đứng dậy vươn vai.
- `[LOI CAM BIEN]` hoặc `MPU1=`/`MPU2=` khác `OK`: lỗi cảm biến I2C — ẩn góc đo (`—`) và dừng cảnh báo.
- `[XYZ g]`: log gia tốc thô khi bật chế độ debug (`d`).

### Ngưỡng đồng bộ logic UI với firmware (`PostureEvaluator`)

- **Cúi thẳng lưng (miễn trừ):** `12° <= pitch1 <= 40°`, `pitch2 >= 6°`, `|pitch1 - pitch2| < 6°`, `|roll1| < 7.5°` → hiển thị *"Nghiêng cả thân (Lưng thẳng)"*, không tính lỗi.
- **Ngả lưng ra sau:** `pitch1 <= -6°` và `|roll1| < 10°` → hiển thị *"Ngả người về phía sau"*, không tính lỗi.
- **Sai tư thế:** ngoài 2 trường hợp trên và thỏa `pitch1 >= 12°`, hoặc (`pitch1 >= 8°` và `pitch1 - pitch2 >= 6°`), hoặc `|roll1| >= 10°`, hoặc AI báo `cui_truoc`/`nghieng_trai`/`nghieng_phai` với `confidence >= 70%`.
- **Cảnh báo:** duy trì sai tư thế liên tục **4 giây (4000 ms)**. Khi bật tùy chọn **Rung & thông báo cảnh báo nền**, app rung nhẹ và gửi thông báo cao ưu tiên (cả khi chạy nền) lúc sai tư thế ≥ 4s hoặc khi nhận `[REMINDER]` 45 phút.
- **Thời gian phiên & cân bằng ngang:** `SessionTimeTracker` đếm thời gian theo dõi, thời gian ngồi đúng/sai, % tư thế tốt, số lần cảnh báo, mốc nhắc vươn vai 45 phút và giờ hiệu chuẩn gần nhất (tự tạm dừng khi đang chuyển động hoặc lỗi cảm biến). `RollBalanceView` hiển thị thanh cân bằng Trái (`+`) ↔ Phải (`−`) với vùng an toàn `±10°`.

## Kiểm tra

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```
