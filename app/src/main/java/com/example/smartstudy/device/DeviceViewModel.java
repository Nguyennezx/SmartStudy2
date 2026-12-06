package com.example.smartstudy.device;

import android.app.Application;
import android.os.Bundle;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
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
        setEnabled(false);
        ble.startScan();
    }

    public void connect(String address) {
        setEnabled(false);
        ble.connect(address);
    }

    /** Stops scanning if user leaves the app while still searching; active BLE stays connected via service. */
    public void stopScanInBackground() {
        ble.stopScanIfScanning();
    }
    /** UI-only preview state. Never writes simulated samples to the database. */
    public static final class PreviewState {
        public final int angle, baseline, threshold, delaySeconds;
        public final boolean enabled;

        private PreviewState(int angle, int baseline, int threshold, int delaySeconds,
                             boolean enabled) {
            this.angle = angle;
            this.baseline = baseline;
            this.threshold = threshold;
            this.delaySeconds = delaySeconds;
            this.enabled = enabled;
        }

        public int relativeAngle() { return angle - baseline; }
        public boolean outsideThreshold() { return Math.abs(relativeAngle()) > threshold; }
    }

    private final MutableLiveData<PreviewState> state = new MutableLiveData<>(
            new PreviewState(8, 0, 12, 4, false));
    private boolean initialized;

    public LiveData<PreviewState> getState() { return state; }

    public void setAngle(int angle) {
        PreviewState old = state.getValue();
        update(Math.max(-30, Math.min(60, angle)), old.baseline, old.threshold,
                old.delaySeconds, old.enabled);
    }

    public void setEnabled(boolean enabled) {
        PreviewState old = state.getValue();
        update(old.angle, old.baseline, old.threshold, old.delaySeconds, enabled);
    }

    public void calibrate() {
        PreviewState old = state.getValue();
        if (old.enabled) update(old.angle, old.angle, old.threshold, old.delaySeconds, true);
    }

    public void resetPose() {
        PreviewState old = state.getValue();
        update(0, 0, old.threshold, old.delaySeconds, old.enabled);
    }

    public void setThreshold(int threshold) {
        PreviewState old = state.getValue();
        update(old.angle, old.baseline, Math.max(5, Math.min(30, threshold)),
                old.delaySeconds, old.enabled);
    }

    public void setDelaySeconds(int seconds) {
        PreviewState old = state.getValue();
        update(old.angle, old.baseline, old.threshold, Math.max(1, Math.min(10, seconds)),
                old.enabled);
    }

    private void update(int angle, int baseline, int threshold, int delay, boolean enabled) {
        state.setValue(new PreviewState(angle, baseline, threshold, delay, enabled));
    }

    public void restore(Bundle saved) {
        if (initialized) return;
        initialized = true;
        if (saved == null) return;
        update(saved.getInt("device.angle", 8), saved.getInt("device.baseline", 0),
                saved.getInt("device.threshold", 12), saved.getInt("device.delay", 4),
                saved.getBoolean("device.enabled", false));
    }

    public void save(Bundle out) {
        PreviewState current = state.getValue();
        out.putInt("device.angle", current.angle);
        out.putInt("device.baseline", current.baseline);
        out.putInt("device.threshold", current.threshold);
        out.putInt("device.delay", current.delaySeconds);
        out.putBoolean("device.enabled", current.enabled);
    }
}
