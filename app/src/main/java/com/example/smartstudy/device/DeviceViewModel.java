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

    public SmartStudyBleClient getBle() { return ble; }

    public void startScan() {
        ble.startScan();
    }

    public void connect(String address) {
        ble.connect(address);
    }

    /** Stops scanning if user leaves the app while still searching; active BLE stays connected via service. */
    public void stopScanInBackground() {
        ble.stopScanIfScanning();
    }
}
