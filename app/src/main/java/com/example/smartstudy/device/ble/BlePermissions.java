package com.example.smartstudy.device.ble;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

public final class BlePermissions {
    private BlePermissions() { }

    // Trả về danh sách quyền Bluetooth cần xin theo phiên bản Android (Android 12+ dùng SCAN/CONNECT, cũ hơn dùng Vị trí).
    public static String[] required() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    // Kiểm tra người dùng đã cấp đủ toàn bộ quyền Bluetooth bắt buộc chưa.
    public static boolean granted(Context context) {
        for (String permission : required()) {
            if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    // Kiểm tra quyền hiện thông báo cảnh báo (bắt buộc từ Android 13 / API 33 trở lên).
    public static boolean notificationsGranted(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }
}
