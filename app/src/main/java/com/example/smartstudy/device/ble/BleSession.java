package com.example.smartstudy.device.ble;

import android.content.Context;

/** Process-wide holder so an active BLE connection survives Fragment/Activity backgrounding. */
public final class BleSession {
    private static SmartStudyBleClient instance;

    private BleSession() { }

    // Lấy thực thể SmartStudyBleClient duy nhất của toàn app (tạo mới nếu chưa có).
    public static synchronized SmartStudyBleClient get(Context context) {
        if (instance == null) {
            instance = new SmartStudyBleClient(context.getApplicationContext());
        }
        return instance;
    }

    // Lấy SmartStudyBleClient nếu đã khởi tạo từ trước, không tự tạo mới để tránh đụng Bluetooth thừa.
    public static synchronized SmartStudyBleClient peek() {
        return instance;
    }
}
