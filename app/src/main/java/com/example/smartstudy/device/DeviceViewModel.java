package com.example.smartstudy.device;

import android.app.Application;

import androidx.lifecycle.AndroidViewModel;

import com.example.smartstudy.device.ble.BleSession;
import com.example.smartstudy.device.ble.SmartStudyBleClient;

public class DeviceViewModel extends AndroidViewModel {
    private final SmartStudyBleClient ble;

    public DeviceViewModel(Application application) {
        super(application);
        ble = BleSession.get(application);
    }

    // Trả về đối tượng SmartStudyBleClient dùng chung để Fragment quan sát LiveData và gửi lệnh.
    public SmartStudyBleClient getBle() { return ble; }

    // Bắt đầu quét tìm thiết bị SmartStudy-BLE xung quanh.
    public void startScan() {
        ble.startScan();
    }

    // Kết nối tới thiết bị BLE theo địa chỉ MAC đã chọn.
    public void connect(String address) {
        ble.connect(address);
    }

    // Dừng quét nếu người dùng ẩn app lúc đang tìm thiết bị (kết nối đang chạy vẫn được giữ bởi Service).
    public void stopScanInBackground() {
        ble.stopScanIfScanning();
    }
}
