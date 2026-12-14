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
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;

import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.R;
import com.example.smartstudy.auth.FirestoreCloudSync;
import com.example.smartstudy.statistics.data.PostureHistoryDAO;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

/** Foreground-only BLE UART client. All state and GATT operations run on the main thread. */
@SuppressLint("MissingPermission") // Every entry point checks runtime permissions; callbacks catch revocation.
public final class SmartStudyBleClient {
    public static final String DEVICE_NAME = "SmartStudy-BLE";
    public static final UUID SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    public static final UUID RX = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    public static final UUID TX = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final byte[] CMD_CALIBRATE = new byte[]{'c', '\n'};
    private static final byte[] CMD_RESET = new byte[]{'r'};

    private static final long SCAN_TIMEOUT_MS = 12_000;
    private static final long GATT_TIMEOUT_MS = 15_000;
    private static final long SAMPLE_TIMEOUT_MS = 5_000;
    private static final long CALIBRATION_TIMEOUT_MS = 10_000;
    private static final long CHECKPOINT_INTERVAL_MS = 30_000;
    private static final long MIN_PERSIST_TRACKED_MS = 3_000;

    public enum Phase { IDLE, SCANNING, CONNECTING, DISCOVERING, SUBSCRIBING, READY, DISCONNECTED, ERROR }

    public enum Calibration {
        NONE,
        NEEDS_CALIB,
        SENDING,
        SENT,
        CALIBRATING,
        READY,
        ERROR,
        UNCONFIRMED
    }

    private enum CommandType { CALIBRATE, RESET }

    private static final class PendingWrite {
        final CommandType type;
        final byte[] payload;
        PendingWrite(CommandType type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }
    }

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

    private static final String PREFS_NAME = "smartstudy_device_prefs";
    private static final String KEY_PHONE_ALERT = "phone_alert_enabled";

    public static final class State {
        public final Phase phase;
        public final String detail, mpuStatus;
        public final List<NearbyDevice> devices;
        public final PostureSample sample;
        public final PostureEvaluator.Result evaluation;
        public final SessionTimeTracker.Snapshot session;
        public final Calibration calibration;
        public final boolean sensorError;
        public final boolean reminderActive;
        public final int reminderCount;
        public final boolean phoneAlertEnabled;
        public final long receivedLines;

        State(Phase phase, String detail, String mpuStatus,
              List<NearbyDevice> devices, PostureSample sample, PostureEvaluator.Result evaluation,
              SessionTimeTracker.Snapshot session, Calibration calibration, boolean sensorError,
              boolean reminderActive, int reminderCount,
              boolean phoneAlertEnabled, long receivedLines) {
            this.phase = phase;
            this.detail = detail;
            this.mpuStatus = mpuStatus;
            this.devices = Collections.unmodifiableList(devices);
            this.sample = sample;
            this.evaluation = evaluation;
            this.session = session;
            this.calibration = calibration;
            this.sensorError = sensorError;
            this.reminderActive = reminderActive;
            this.reminderCount = reminderCount;
            this.phoneAlertEnabled = phoneAlertEnabled;
            this.receivedLines = receivedLines;
        }

        public boolean active() {
            return phase == Phase.SCANNING || connectedOrConnecting();
        }

        public boolean connectedOrConnecting() {
            return phase == Phase.CONNECTING || phase == Phase.DISCOVERING
                    || phase == Phase.SUBSCRIBING || phase == Phase.READY;
        }
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final SharedPreferences prefs;
    private final PostureAlertNotifier notifier;
    private final PostureHistoryDAO historyDao;
    private final FirestoreCloudSync cloudSync;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final Map<String, BluetoothDevice> found = new LinkedHashMap<>();
    private final Map<String, NearbyDevice> nearby = new LinkedHashMap<>();
    private final BleLineDecoder decoder = new BleLineDecoder();
    private final PostureEvaluator evaluator = new PostureEvaluator();
    private final SessionTimeTracker sessionTracker = new SessionTimeTracker();
    private final Queue<PendingWrite> writeQueue = new ArrayDeque<>();
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx;
    private PendingWrite inFlightWrite;
    private Phase phase = Phase.IDLE;
    private Calibration calibration = Calibration.NONE;
    private String detail = "", mpuStatus = "";
    private PostureSample sample;
    private PostureEvaluator.Result evaluation = PostureEvaluator.Result.empty();
    private SessionTimeTracker.Snapshot session = SessionTimeTracker.Snapshot.empty();
    private boolean sensorError;
    private boolean reminderActive;
    private int reminderCount;
    private boolean phoneAlertEnabled;
    private long receivedLines;
    private long activeSessionRowId = -1L;
    private long lastCheckpointMonotonicMs;
    private String connectedDeviceName = DEVICE_NAME;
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
        if (phase == Phase.READY && !sensorError) {
            sample = null;
            evaluation = evaluator.evaluate(null, false, SystemClock.elapsedRealtime());
            session = sessionTracker.onPauseOrError();
            notifier.cancelPostureAlert();
            detail = context.getString(R.string.ble_stale);
            publish();
        }
    }
    private final Runnable calibrationTimeout = () -> {
        if (calibration == Calibration.SENT || calibration == Calibration.CALIBRATING) {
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
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.phoneAlertEnabled = prefs.getBoolean(KEY_PHONE_ALERT, true);
        this.notifier = new PostureAlertNotifier(this.context);
        this.historyDao = new PostureHistoryDAO(this.context);
        this.cloudSync = new FirestoreCloudSync(this.context);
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

    // Kiểm tra thiết bị quét được có đúng tên "SmartStudy-BLE" hoặc phát đúng Nordic UART Service UUID hay không.
    static boolean matchesSmartStudyDevice(String rawName, List<UUID> serviceUuids) {
        if (rawName != null && DEVICE_NAME.equalsIgnoreCase(rawName.trim())) return true;
        return serviceUuids != null && serviceUuids.contains(SERVICE);
    }

    // Bắt đầu quét BLE (lọc riêng thiết bị SmartStudy-BLE trong tối đa 12 giây).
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
                        String rawName = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
                        if (rawName == null) rawName = result.getDevice().getName();
                        List<UUID> advertisedUuids = null;
                        if (result.getScanRecord() != null && result.getScanRecord().getServiceUuids() != null) {
                            advertisedUuids = new ArrayList<>();
                            for (ParcelUuid parcelUuid : result.getScanRecord().getServiceUuids()) {
                                if (parcelUuid != null && parcelUuid.getUuid() != null) {
                                    advertisedUuids.add(parcelUuid.getUuid());
                                }
                            }
                        }
                        if (!matchesSmartStudyDevice(rawName, advertisedUuids)) return;

                        String displayName = (rawName == null || rawName.trim().isEmpty())
                                ? DEVICE_NAME : rawName.trim();
                        boolean isNew = !found.containsKey(address);
                        found.put(address, result.getDevice());
                        nearby.put(address, new NearbyDevice(address, displayName, result.getRssi(), true));
                        if (isNew) {
                            detail = context.getString(R.string.ble_choose_device);
                            publish();
                        } else {
                            publishThrottled();
                        }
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
            // Restrict BLE scan strictly to SmartStudy-BLE (by advertised Nordic UART service UUID or exact name).
            List<ScanFilter> filters = Arrays.asList(
                    new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build(),
                    new ScanFilter.Builder().setDeviceName(DEVICE_NAME).build());
            scanner.startScan(filters, new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
            handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS);
        } catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
        catch (IllegalStateException ignored) { fail(R.string.ble_scan_failed); }
    }

    // Kết nối BluetoothGatt tới địa chỉ MAC đã chọn từ danh sách quét được.
    public void connect(String address) {
        if (closed) return;
        BluetoothDevice device = found.get(address);
        if (device == null || !BlePermissions.granted(context)) {
            fail(R.string.ble_permission_required);
            return;
        }
        NearbyDevice chosen = nearby.get(address);
        String targetName = chosen != null && chosen.name != null && !chosen.name.trim().isEmpty()
                ? chosen.name.trim() : DEVICE_NAME;
        releaseConnection();
        connectedDeviceName = targetName;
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

    // Tạo BluetoothGattCallback xử lý toàn bộ vòng đời GATT (kết nối, tìm Service, bật Notify, nhận byte, gửi lệnh).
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
                    PendingWrite finished = inFlightWrite;
                    inFlightWrite = null;
                    if (status != BluetoothGatt.GATT_SUCCESS) { fail(R.string.ble_write_failed); return; }
                    if (finished != null && finished.type == CommandType.CALIBRATE
                            && calibration == Calibration.SENDING) {
                        calibration = Calibration.SENT;
                        handler.removeCallbacks(calibrationTimeout);
                        handler.postDelayed(calibrationTimeout, CALIBRATION_TIMEOUT_MS);
                    }
                    drainWriteQueue();
                    publish();
                });
            }
        };
    }

    // Xử lý mảng byte nhận được: ghép dòng, phân tích sự kiện/CSV, đánh giá 4s, cộng giờ phiên, báo rung và lưu checkpoint.
    private void acceptBytes(byte[] value) {
        if (phase != Phase.READY && phase != Phase.SUBSCRIBING) return;
        List<String> lines = decoder.append(value);
        if (lines.isEmpty()) return;
        boolean urgentPublish = false;
        boolean wasAlertActive = evaluation.alertActive;
        long nowMs = SystemClock.elapsedRealtime();
        long wallMs = System.currentTimeMillis();

        for (String line : lines) {
            receivedLines++;
            FirmwareLineParser parsed = FirmwareLineParser.parse(line);

            if (parsed.hasMpuStatus()) {
                mpuStatus = parsed.formatMpuSummary();
            }

            if (parsed.sensorError) {
                sensorError = true;
                sample = null;
                evaluation = evaluator.evaluate(null, true, nowMs);
                session = sessionTracker.onPauseOrError();
                notifier.cancelPostureAlert();
                handler.removeCallbacks(sampleTimeout);
                detail = parsed.hasMpuStatus()
                        ? context.getString(R.string.ble_sensor_error_detail, mpuStatus)
                        : context.getString(R.string.ble_sensor_error);
                urgentPublish = true;
                continue;
            }

            if (parsed.bleOk) {
                sensorError = false;
                detail = parsed.hasMpuStatus()
                        ? context.getString(R.string.ble_ok_status, mpuStatus)
                        : context.getString(R.string.ble_receiving);
                urgentPublish = true;
            }

            if (parsed.calibrating) {
                calibration = Calibration.CALIBRATING;
                handler.removeCallbacks(calibrationTimeout);
                handler.postDelayed(calibrationTimeout, CALIBRATION_TIMEOUT_MS);
                urgentPublish = true;
            }
            if (parsed.calibSuccess) {
                calibration = Calibration.READY;
                session = sessionTracker.onCalibrated(wallMs);
                handler.removeCallbacks(calibrationTimeout);
                urgentPublish = true;
            }
            if (parsed.calibError) {
                calibration = Calibration.ERROR;
                handler.removeCallbacks(calibrationTimeout);
                urgentPublish = true;
            }
            if (parsed.reminder) {
                reminderActive = true;
                reminderCount++;
                session = sessionTracker.onReminder(wallMs);
                if (phoneAlertEnabled) notifier.notifyStretchReminder();
                urgentPublish = true;
            }
            if (parsed.needsCalib && calibration != Calibration.SENDING
                    && calibration != Calibration.SENT
                    && calibration != Calibration.CALIBRATING) {
                if (calibration != Calibration.NEEDS_CALIB) urgentPublish = true;
                calibration = Calibration.NEEDS_CALIB;
            }

            if (parsed.sample != null) {
                sensorError = false;
                sample = parsed.sample;
                if (!parsed.needsCalib && (calibration == Calibration.NONE
                        || calibration == Calibration.NEEDS_CALIB
                        || calibration == Calibration.UNCONFIRMED)) {
                    calibration = Calibration.READY;
                    urgentPublish = true;
                }
                evaluation = evaluator.evaluate(sample, false, nowMs);
                session = sessionTracker.onSample(evaluation, nowMs, wallMs);
                if (session.trackedMs >= MIN_PERSIST_TRACKED_MS
                        && (lastCheckpointMonotonicMs == 0L
                        || nowMs - lastCheckpointMonotonicMs >= CHECKPOINT_INTERVAL_MS)) {
                    persistCurrentSession(nowMs, wallMs);
                }
                detail = context.getString(R.string.ble_receiving);
                handler.removeCallbacks(sampleTimeout);
                handler.postDelayed(sampleTimeout, SAMPLE_TIMEOUT_MS);
            } else if (parsed.motionPaused) {
                evaluator.reset();
                if (sample != null) {
                    evaluation = new PostureEvaluator.Result(
                            PostureEvaluator.Category.MOVING, false, false, 0L);
                }
                session = sessionTracker.onSample(evaluation, nowMs);
            } else if (!parsed.recognized() || line.contains("[CSV:")) {
                // Unknown corrupt frame or malformed CSV must not be displayed as a valid sample.
                sample = null;
                evaluation = evaluator.evaluate(null, false, nowMs);
                session = sessionTracker.onPauseOrError();
                detail = context.getString(R.string.ble_invalid_sample);
                urgentPublish = true;
            }
        }

        if (!wasAlertActive && evaluation.alertActive) {
            if (phoneAlertEnabled) notifier.notifyBadPosture(evaluation.category);
        } else if (wasAlertActive && !evaluation.alertActive) {
            notifier.cancelPostureAlert();
        }

        if (urgentPublish || evaluation.alertActive != wasAlertActive) {
            handler.removeCallbacks(publishReading);
            publishPending = false;
            publish();
        } else {
            publishThrottled();
        }
    }

    // Gửi lệnh "c\n" sang thiết bị để lấy mốc chuẩn 0° tại tư thế đang ngồi thẳng.
    public void calibrate() {
        if (closed || phase != Phase.READY || rx == null || gatt == null
                || calibration == Calibration.SENDING
                || calibration == Calibration.SENT
                || calibration == Calibration.CALIBRATING) return;
        calibration = Calibration.SENDING;
        enqueueWrite(new PendingWrite(CommandType.CALIBRATE, CMD_CALIBRATE));
        publish();
    }

    // Gửi lệnh "r" để xóa mốc chuẩn và tắt cảnh báo ngay lập tức.
    public void resetCalibrationAndAlert() {
        if (closed || phase != Phase.READY || rx == null || gatt == null) return;
        handler.removeCallbacks(calibrationTimeout);
        evaluator.reset();
        session = sessionTracker.onCalibrationCleared();
        notifier.cancelPostureAlert();
        if (sample != null && !sensorError) {
            evaluation = new PostureEvaluator.Result(evaluation.category, evaluation.badPosture, false, 0L);
        }
        calibration = Calibration.NEEDS_CALIB;
        enqueueWrite(new PendingWrite(CommandType.RESET, CMD_RESET));
        publish();
    }

    // Ép lưu ngay tiến độ phiên đang theo dõi xuống SQLite (nếu đã đo >= 3 giây).
    public void flushSessionCheckpoint() {
        if (closed) return;
        if (session.trackedMs >= MIN_PERSIST_TRACKED_MS) {
            persistCurrentSession(SystemClock.elapsedRealtime(), System.currentTimeMillis());
        }
    }

    // Ghi/cập nhật dòng phiên đo hiện tại vào bảng SQLite posture_sessions và kích hoạt đồng bộ Cloud ngầm.
    private void persistCurrentSession(long nowMonotonicMs, long nowWallMs) {
        SessionTimeTracker.Snapshot current = session;
        long trackedSec = current.trackedMs / 1000L;
        if (trackedSec <= 0L) return;
        long goodSec = Math.min(trackedSec, current.goodMs / 1000L);
        long badSec = Math.min(trackedSec, current.badMs / 1000L);
        long forwardSec = current.forwardMs / 1000L;
        long leftSec = current.leftMs / 1000L;
        long rightSec = current.rightMs / 1000L;
        long startWall = current.startedAtWallMs > 0L ? current.startedAtWallMs : nowWallMs;
        activeSessionRowId = historyDao.upsertSession(
                activeSessionRowId,
                startWall,
                nowWallMs,
                trackedSec,
                goodSec,
                badSec,
                forwardSec,
                leftSec,
                rightSec,
                current.alertCount,
                connectedDeviceName);
        lastCheckpointMonotonicMs = nowMonotonicMs;
        cloudSync.uploadQuietlyIfSignedIn(false);
    }

    // Đặt lại đồng hồ thống kê phiên hiện tại về 0 (lưu lại phiên cũ trước khi reset) mà không ngắt BLE.
    public void resetSessionStats() {
        if (closed) return;
        flushSessionCheckpoint();
        activeSessionRowId = -1L;
        lastCheckpointMonotonicMs = 0L;
        session = sessionTracker.resetSession();
        publish();
    }

    // Bật/tắt chế độ rung và thông báo cảnh báo trên điện thoại rồi lưu vào SharedPreferences.
    public void setPhoneAlertEnabled(boolean enabled) {
        if (closed || phoneAlertEnabled == enabled) return;
        phoneAlertEnabled = enabled;
        prefs.edit().putBoolean(KEY_PHONE_ALERT, enabled).apply();
        if (!enabled) notifier.cancelPostureAlert();
        publish();
    }

    // Ẩn banner nhắc đứng dậy vươn vai khi người dùng bấm vào thông báo.
    public void dismissReminder() {
        if (!reminderActive) return;
        reminderActive = false;
        publish();
    }

    // Đưa lệnh ghi BLE vào hàng đợi để đảm bảo chỉ gửi từng lệnh một, tránh xung đột GATT.
    private void enqueueWrite(PendingWrite write) {
        if (!BlePermissions.granted(context)) { fail(R.string.ble_permission_required); return; }
        if (writeQueue.size() >= 4) writeQueue.poll();
        writeQueue.offer(write);
        if (inFlightWrite == null) drainWriteQueue();
    }

    // Lấy lệnh tiếp theo trong hàng đợi và thực hiện writeCharacteristic xuống RX UUID.
    private void drainWriteQueue() {
        if (closed || phase != Phase.READY || rx == null || gatt == null || inFlightWrite != null) return;
        PendingWrite next = writeQueue.poll();
        if (next == null) return;
        if (!BlePermissions.granted(context)) { fail(R.string.ble_permission_required); return; }
        int writeType = (rx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        try {
            boolean accepted;
            if (Build.VERSION.SDK_INT >= 33) {
                accepted = gatt.writeCharacteristic(rx, next.payload.clone(), writeType)
                        == BluetoothStatusCodes.SUCCESS;
            } else {
                rx.setWriteType(writeType);
                rx.setValue(next.payload.clone());
                accepted = gatt.writeCharacteristic(rx);
            }
            if (!accepted) { fail(R.string.ble_write_failed); return; }
            inFlightWrite = next;
            armOperationTimeout();
        } catch (SecurityException ignored) { fail(R.string.ble_permission_required); }
        catch (IllegalStateException | IllegalArgumentException ignored) { fail(R.string.ble_write_failed); }
    }

    /** Stops only active scanning (keeps an established GATT connection alive in background). */
    public void stopScanIfScanning() {
        if (phase != Phase.SCANNING) return;
        stopScan();
        phase = Phase.IDLE;
        detail = context.getString(nearby.isEmpty() ? R.string.device_not_connected : R.string.ble_choose_device);
        publish();
    }

    // Ngắt kết nối BLE hiện tại, giải phóng tài nguyên GATT và cập nhật trạng thái DISCONNECTED.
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

    // Đóng kết nối GATT, hủy các hẹn giờ, lưu checkpoint cuối và xóa sạch trạng thái phiên cũ.
    private void releaseConnection() {
        generation++;
        stopScan();
        handler.removeCallbacks(operationTimeout);
        handler.removeCallbacks(sampleTimeout);
        handler.removeCallbacks(calibrationTimeout);
        handler.removeCallbacks(publishReading);
        publishPending = false;
        writeQueue.clear();
        inFlightWrite = null;
        BluetoothGatt previous = gatt;
        gatt = null;
        rx = null;
        if (previous != null) {
            try { previous.disconnect(); } catch (SecurityException | IllegalStateException ignored) { }
            try { previous.close(); } catch (SecurityException ignored) { }
        }
        flushSessionCheckpoint();
        activeSessionRowId = -1L;
        lastCheckpointMonotonicMs = 0L;
        connectedDeviceName = DEVICE_NAME;
        decoder.reset();
        evaluator.reset();
        session = sessionTracker.resetAll();
        notifier.cancelAll();
        sample = null;
        evaluation = PostureEvaluator.Result.empty();
        sensorError = false;
        reminderActive = false;
        mpuStatus = "";
        receivedLines = 0;
        calibration = Calibration.NONE;
    }

    // Gom tốc độ cập nhật giao diện tối đa mỗi 100ms để UI mượt và tiết kiệm pin.
    private void publishThrottled() {
        if (!publishPending) {
            publishPending = true;
            handler.postDelayed(publishReading, 100);
        }
    }

    // Tạo bản chụp State mới phát ra LiveData cho DeviceFragment và đồng bộ trạng thái lên BleForegroundService.
    private void publish() {
        if (!closed) {
            List<NearbyDevice> devices = new ArrayList<>(nearby.values());
            devices.sort((first, second) -> Boolean.compare(second.smartStudy, first.smartStudy));
            State snapshot = new State(
                    phase, detail, mpuStatus, devices, sample,
                    evaluation, session, calibration, sensorError, reminderActive, reminderCount,
                    phoneAlertEnabled, receivedLines);
            state.setValue(snapshot);
            BleForegroundService.sync(context, snapshot);
        }
    }

    public void close() {
        if (closed) return;
        releaseConnection();
        BleForegroundService.stop(context);
        closed = true;
        context.unregisterReceiver(bluetoothReceiver);
    }
}
