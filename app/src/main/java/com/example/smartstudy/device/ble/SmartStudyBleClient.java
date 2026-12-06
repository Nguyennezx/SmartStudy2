package com.example.smartstudy.device.ble;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Foreground-only BLE UART client. All state and GATT operations run on the main thread. */
@SuppressLint("MissingPermission") // Every entry point checks runtime permissions; callbacks catch revocation.
public final class SmartStudyBleClient {
    public static final UUID SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    public static final UUID RX = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    public static final UUID TX = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final byte[] CALIBRATE = new byte[]{0x63, 0x0A};
    private static final long SCAN_TIMEOUT_MS = 12_000;
    private static final long GATT_TIMEOUT_MS = 15_000;
    private static final long SAMPLE_TIMEOUT_MS = 5_000;

    public enum Phase { IDLE, SCANNING, CONNECTING, DISCOVERING, SUBSCRIBING, READY, DISCONNECTED, ERROR }
    public enum Calibration { NONE, SENDING, SENT, ACKNOWLEDGED, UNCONFIRMED }

    public static final class NearbyDevice {
        public final String address, name;
        public final int rssi;
        public final boolean smartStudy;
        NearbyDevice(String address, String name, int rssi, boolean smartStudy) {
            this.address = address;
            this.name = name;
            this.rssi = rssi;
            this.smartStudy = smartStudy;
        }
    }

    public static final class State {
        public final Phase phase;
        public final String detail, rawLine;
        public final List<NearbyDevice> devices;
        public final PostureSample sample;
        public final Calibration calibration;
        public final long receivedLines;

        State(Phase phase, String detail, String rawLine, List<NearbyDevice> devices,
              PostureSample sample, Calibration calibration, long receivedLines) {
            this.phase = phase;
            this.detail = detail;
            this.rawLine = rawLine;
            this.devices = Collections.unmodifiableList(devices);
            this.sample = sample;
            this.calibration = calibration;
            this.receivedLines = receivedLines;
        }

        public boolean active() {
            return phase == Phase.SCANNING || phase == Phase.CONNECTING || phase == Phase.DISCOVERING
                    || phase == Phase.SUBSCRIBING || phase == Phase.READY;
        }
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final Map<String, BluetoothDevice> found = new LinkedHashMap<>();
    private final Map<String, NearbyDevice> nearby = new LinkedHashMap<>();
    private final BleLineDecoder decoder = new BleLineDecoder();
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx;
    private Phase phase = Phase.IDLE;
    private Calibration calibration = Calibration.NONE;
    private String detail = "", rawLine = "";
    private PostureSample sample;
    private long receivedLines;
    private int generation;
    private boolean closed;
    private boolean publishPending;

    private final Runnable publishReading = () -> { publishPending = false; publish(); };
    private final Runnable scanTimeout = this::onScanTimeout;
    private void onScanTimeout() {
        stopScan();
        phase = Phase.IDLE;
        detail = context.getString(nearby.isEmpty() ? R.string.ble_not_found : R.string.ble_choose_device);
        publish();
    }
    private final Runnable operationTimeout = () -> fail(R.string.ble_timeout);
    private final Runnable sampleTimeout = this::onSampleTimeout;
    private void onSampleTimeout() {
        if (phase == Phase.READY) {
            sample = null;
            detail = context.getString(R.string.ble_stale);
            publish();
        }
    }
    private final Runnable calibrationTimeout = () -> {
        if (calibration == Calibration.SENT) {
            calibration = Calibration.UNCONFIRMED;
            publish();
        }
    };
    private final BroadcastReceiver bluetoothReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())
                    && intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) != BluetoothAdapter.STATE_ON) {
                if (phase != Phase.IDLE && phase != Phase.DISCONNECTED) fail(R.string.ble_bluetooth_off);
            }
        }
    };

    public SmartStudyBleClient(Context context) {
        this.context = context.getApplicationContext();
        BluetoothManager manager = this.context.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        ContextCompat.registerReceiver(this.context, bluetoothReceiver,
                new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED);
        publish();
    }

    public LiveData<State> getState() { return state; }

    public boolean supported() {
        return adapter != null && context.getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE);
    }

    public boolean bluetoothEnabled() {
        try { return adapter != null && BlePermissions.granted(context) && adapter.isEnabled(); }
        catch (SecurityException ignored) { return false; }
    }

    public boolean locationEnabledIfRequired() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return true;
        LocationManager manager = context.getSystemService(LocationManager.class);
        return manager != null && (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
    }

    public void startScan() {
        if (closed) return;
        if (!supported()) { fail(R.string.ble_unsupported); return; }
        if (!BlePermissions.granted(context)) { fail(R.string.ble_permission_required); return; }
        if (!bluetoothEnabled()) { fail(R.string.ble_bluetooth_off); return; }
        if (!locationEnabledIfRequired()) { fail(R.string.ble_location_required); return; }
        releaseConnection();
        found.clear();
        nearby.clear();
        phase = Phase.SCANNING;
        detail = context.getString(R.string.ble_scanning);
        publish();
        final int attempt = generation;
        scanCallback = new ScanCallback() {
            @Override public void onScanResult(int callbackType, ScanResult result) {
                handler.post(() -> {
                    if (closed || attempt != generation || phase != Phase.SCANNING) return;
                    try {
                        if (!result.isConnectable()) return;
                        String address = result.getDevice().getAddress();
                        String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
                        if (name == null) name = result.getDevice().getName();
                        if (name == null || name.trim().isEmpty()) name = context.getString(R.string.ble_unknown_name);
                        boolean smartStudy = "SmartStudy-BLE".equalsIgnoreCase(name.trim())
                                || (result.getScanRecord() != null && result.getScanRecord().getServiceUuids() != null
                                && result.getScanRecord().getServiceUuids().contains(new ParcelUuid(SERVICE)));
                        if (found.size() >= 40 && !found.containsKey(address)) {
                            if (!smartStudy) return;
                            String oldest = found.keySet().iterator().next();
                            found.remove(oldest);
                            nearby.remove(oldest);
                        }
                        found.put(address, result.getDevice());
                        nearby.put(address, new NearbyDevice(address, name, result.getRssi(), smartStudy));
                        publishThrottled();
                    } catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
                });
            }

            @Override public void onScanFailed(int errorCode) {
                handler.post(() -> {
                    if (attempt == generation && phase == Phase.SCANNING) fail(R.string.ble_scan_failed);
                });
            }
        };
        try {
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) { fail(R.string.ble_bluetooth_off); return; }
            // Let the user choose any connectable BLE device; validate its GATT service after connecting.
            scanner.startScan(null, new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
            handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS);
        } catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
        catch (IllegalStateException ignored) { fail(R.string.ble_scan_failed); }
    }

    public void connect(String address) {
        if (closed) return;
        BluetoothDevice device = found.get(address);
        if (device == null || !BlePermissions.granted(context)) {
            fail(R.string.ble_permission_required);
            return;
        }
        releaseConnection();
        nearby.clear();
        phase = Phase.CONNECTING;
        detail = context.getString(R.string.ble_connecting);
        publish();
        final int attempt = generation;
        try {
            gatt = device.connectGatt(context, false, callback(attempt), BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) { fail(R.string.ble_connect_failed); return; }
            armOperationTimeout();
        } catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
        catch (IllegalArgumentException ignored) { fail(R.string.ble_connect_failed); }
    }

    private BluetoothGattCallback callback(int attempt) {
        return new BluetoothGattCallback() {
            private void dispatch(BluetoothGatt source, Runnable action) {
                handler.post(() -> {
                    if (closed || attempt != generation || source != gatt) return;
                    if (!BlePermissions.granted(context)) { fail(R.string.ble_permission_required); return; }
                    try { action.run(); }
                    catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
                    catch (IllegalStateException ignored) { fail(R.string.ble_connect_failed); }
                });
            }

            @Override public void onConnectionStateChange(BluetoothGatt source, int status, int newState) {
                dispatch(source, () -> {
                    if (status != BluetoothGatt.GATT_SUCCESS) { fail(R.string.ble_connect_failed); return; }
                    if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        disconnect(R.string.ble_disconnected);
                    } else if (newState == BluetoothProfile.STATE_CONNECTED && phase == Phase.CONNECTING) {
                        phase = Phase.DISCOVERING;
                        detail = context.getString(R.string.ble_discovering);
                        publish();
                        if (!source.discoverServices()) { fail(R.string.ble_service_missing); return; }
                        armOperationTimeout();
                    }
                });
            }

            @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
                dispatch(source, () -> {
                    if (phase != Phase.DISCOVERING) return;
                    if (status != BluetoothGatt.GATT_SUCCESS) { fail(R.string.ble_service_missing); return; }
                    BluetoothGattService service = source.getService(SERVICE);
                    BluetoothGattCharacteristic tx = service == null ? null : service.getCharacteristic(TX);
                    rx = service == null ? null : service.getCharacteristic(RX);
                    if (tx == null || rx == null
                            || (tx.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0
                            || (rx.getProperties() & (BluetoothGattCharacteristic.PROPERTY_WRITE
                            | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) == 0) {
                        fail(R.string.ble_service_missing); return;
                    }
                    BluetoothGattDescriptor ccc = tx.getDescriptor(CCC);
                    if (ccc == null || !source.setCharacteristicNotification(tx, true)) {
                        fail(R.string.ble_subscribe_failed); return;
                    }
                    phase = Phase.SUBSCRIBING;
                    detail = context.getString(R.string.ble_subscribing);
                    publish();
                    boolean accepted;
                    if (Build.VERSION.SDK_INT >= 33) {
                        accepted = source.writeDescriptor(ccc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                                == BluetoothStatusCodes.SUCCESS;
                    } else {
                        ccc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        accepted = source.writeDescriptor(ccc);
                    }
                    if (!accepted) { fail(R.string.ble_subscribe_failed); return; }
                    armOperationTimeout();
                });
            }

            @Override public void onDescriptorWrite(BluetoothGatt source, BluetoothGattDescriptor descriptor, int status) {
                dispatch(source, () -> {
                    if (phase != Phase.SUBSCRIBING || !CCC.equals(descriptor.getUuid())
                            || !TX.equals(descriptor.getCharacteristic().getUuid())) return;
                    if (status != BluetoothGatt.GATT_SUCCESS) { fail(R.string.ble_subscribe_failed); return; }
                    handler.removeCallbacks(operationTimeout);
                    phase = Phase.READY;
                    detail = context.getString(R.string.ble_waiting_data);
                    handler.postDelayed(sampleTimeout, SAMPLE_TIMEOUT_MS);
                    publish();
                });
            }

            @Override public void onCharacteristicChanged(BluetoothGatt source,
                    BluetoothGattCharacteristic characteristic, byte[] value) {
                if (!TX.equals(characteristic.getUuid())) return;
                byte[] copy = value.clone();
                dispatch(source, () -> acceptBytes(copy));
            }

            @Override public void onCharacteristicChanged(BluetoothGatt source,
                    BluetoothGattCharacteristic characteristic) {
                if (Build.VERSION.SDK_INT >= 33 || !TX.equals(characteristic.getUuid())) return;
                byte[] value = characteristic.getValue();
                if (value == null) return;
                byte[] copy = value.clone();
                dispatch(source, () -> acceptBytes(copy));
            }

            @Override public void onCharacteristicWrite(BluetoothGatt source,
                    BluetoothGattCharacteristic characteristic, int status) {
                dispatch(source, () -> {
                    if (!RX.equals(characteristic.getUuid()) || phase != Phase.READY) return;
                    handler.removeCallbacks(operationTimeout);
                    if (status != BluetoothGatt.GATT_SUCCESS) { fail(R.string.ble_write_failed); return; }
                    if (calibration == Calibration.SENDING) {
                        calibration = Calibration.SENT;
                        handler.postDelayed(calibrationTimeout, 8_000);
                        publish();
                    }
                });
            }
        };
    }

    private void acceptBytes(byte[] value) {
        if (phase != Phase.READY && phase != Phase.SUBSCRIBING) return;
        List<String> lines = decoder.append(value);
        if (lines.isEmpty()) return;
        for (String line : lines) {
            rawLine = line;
            receivedLines++;
            boolean ack = line.contains("[NHAN CALIB]");
            if (ack) {
                calibration = Calibration.ACKNOWLEDGED;
                handler.removeCallbacks(calibrationTimeout);
            }
            PostureSample parsed = PostureSample.parse(line);
            if (parsed != null) {
                sample = parsed;
                detail = context.getString(R.string.ble_receiving);
                handler.removeCallbacks(sampleTimeout);
                handler.postDelayed(sampleTimeout, SAMPLE_TIMEOUT_MS);
            } else if (!ack || line.contains("[CSV:")) {
                sample = null;
                detail = context.getString(R.string.ble_invalid_sample);
            }
        }
        publishThrottled();
    }

    /** Exactly the firmware's command; no local fake calibration for real readings. */
    public void calibrate() {
        if (closed || phase != Phase.READY || rx == null || gatt == null
                || calibration == Calibration.SENDING || calibration == Calibration.SENT) return;
        if (!BlePermissions.granted(context)) { fail(R.string.ble_permission_required); return; }
        int writeType = (rx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        try {
            boolean accepted;
            if (Build.VERSION.SDK_INT >= 33) {
                accepted = gatt.writeCharacteristic(rx, CALIBRATE.clone(), writeType) == BluetoothStatusCodes.SUCCESS;
            } else {
                rx.setWriteType(writeType);
                rx.setValue(CALIBRATE.clone());
                accepted = gatt.writeCharacteristic(rx);
            }
            if (!accepted) { fail(R.string.ble_write_failed); return; }
            calibration = Calibration.SENDING;
            armOperationTimeout();
            publish();
        } catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
        catch (IllegalStateException | IllegalArgumentException ignored) { fail(R.string.ble_write_failed); }
    }

    public void disconnect(int message) {
        releaseConnection();
        nearby.clear();
        found.clear();
        phase = Phase.DISCONNECTED;
        detail = context.getString(message);
        publish();
    }

    private void fail(int message) {
        disconnect(message);
        phase = Phase.ERROR;
        publish();
    }

    private void stopScan() {
        handler.removeCallbacks(scanTimeout);
        if (scanner != null && scanCallback != null) {
            try { scanner.stopScan(scanCallback); }
            catch (SecurityException | IllegalStateException ignored) { }
        }
        scanner = null;
        scanCallback = null;
    }

    private void armOperationTimeout() {
        handler.removeCallbacks(operationTimeout);
        handler.postDelayed(operationTimeout, GATT_TIMEOUT_MS);
    }

    private void releaseConnection() {
        generation++;
        stopScan();
        handler.removeCallbacks(operationTimeout);
        handler.removeCallbacks(sampleTimeout);
        handler.removeCallbacks(calibrationTimeout);
        handler.removeCallbacks(publishReading);
        publishPending = false;
        BluetoothGatt previous = gatt;
        gatt = null;
        rx = null;
        if (previous != null) {
            try { previous.disconnect(); } catch (SecurityException | IllegalStateException ignored) { }
            try { previous.close(); } catch (SecurityException ignored) { }
        }
        decoder.reset();
        sample = null;
        rawLine = "";
        receivedLines = 0;
        calibration = Calibration.NONE;
    }

    private void publishThrottled() {
        if (!publishPending) {
            publishPending = true;
            handler.postDelayed(publishReading, 100);
        }
    }

    private void publish() {
        if (!closed) {
            List<NearbyDevice> devices = new ArrayList<>(nearby.values());
            devices.sort((first, second) -> Boolean.compare(second.smartStudy, first.smartStudy));
            state.setValue(new State(phase, detail, rawLine, devices, sample, calibration, receivedLines));
        }
    }

    public void close() {
        if (closed) return;
        releaseConnection();
        closed = true;
        context.unregisterReceiver(bluetoothReceiver);
    }
}
