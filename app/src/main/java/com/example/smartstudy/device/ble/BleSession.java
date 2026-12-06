package com.example.smartstudy.device.ble;

import android.content.Context;

/** Process-wide holder so an active BLE connection survives Fragment/Activity backgrounding. */
public final class BleSession {
    private static SmartStudyBleClient instance;

    private BleSession() { }

    public static synchronized SmartStudyBleClient get(Context context) {
        if (instance == null) {
            instance = new SmartStudyBleClient(context.getApplicationContext());
        }
        return instance;
    }
}
