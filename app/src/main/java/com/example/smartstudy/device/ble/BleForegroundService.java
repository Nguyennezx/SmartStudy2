package com.example.smartstudy.device.ble;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.main.MainActivity;

/**
 * Foreground service keeping the SmartStudy-BLE GATT connection alive when the app moves to background.
 */
public final class BleForegroundService extends Service {
    private static final String CHANNEL_ID = "smartstudy_ble_connection";
    private static final int NOTIFICATION_ID = 4102;
    private static final String ACTION_START_OR_UPDATE = "com.example.smartstudy.ble.ACTION_UPDATE";
    private static final String ACTION_DISCONNECT = "com.example.smartstudy.ble.ACTION_DISCONNECT";
    private static final String EXTRA_STATUS = "ble.status";

    private static boolean running;
    private static String lastStatus = "";

    // Tự động bật, cập nhật chữ hoặc tắt Foreground Service theo trạng thái kết nối BLE hiện tại.
    public static void sync(Context context, SmartStudyBleClient.State state) {
        if (state == null) return;
        boolean shouldRun = state.connectedOrConnecting();
        if (!shouldRun) {
            if (running) stop(context);
            return;
        }
        String status = buildStatusText(context, state);
        if (running && status.equals(lastStatus)) return;
        if (!BlePermissions.granted(context)) return;

        lastStatus = status;
        Intent intent = new Intent(context, BleForegroundService.class)
                .setAction(ACTION_START_OR_UPDATE)
                .putExtra(EXTRA_STATUS, status);
        try {
            if (running) {
                context.startService(intent);
            } else {
                ContextCompat.startForegroundService(context, intent);
                running = true;
            }
        } catch (IllegalStateException | SecurityException ignored) {
            running = false;
        }
    }

    // Dừng Foreground Service và gỡ thông báo thường trực khỏi thanh trạng thái.
    public static void stop(Context context) {
        running = false;
        lastStatus = "";
        try {
            context.stopService(new Intent(context, BleForegroundService.class));
        } catch (IllegalStateException | SecurityException ignored) { }
    }

    // Chọn nội dung trạng thái hiển thị trên thông báo thường trực (lỗi cảm biến, sai tư thế, nhắc đứng dậy, đã kết nối).
    private static String buildStatusText(Context context, SmartStudyBleClient.State state) {
        if (state.sensorError) return context.getString(R.string.ble_notif_sensor_error);
        if (state.evaluation != null && state.evaluation.alertActive) {
            return context.getString(R.string.ble_notif_bad_posture);
        }
        if (state.reminderActive) return context.getString(R.string.ble_notif_reminder);
        if (state.phase == SmartStudyBleClient.Phase.READY) {
            return context.getString(R.string.ble_notif_connected);
        }
        return context.getString(R.string.ble_notif_connecting);
    }

    // Nhận lệnh khởi động/cập nhật thông báo Foreground (kiểu connectedDevice) hoặc xử lý nút "Ngắt kết nối".
    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            BleSession.get(this).disconnect(R.string.ble_disconnected);
            running = false;
            lastStatus = "";
            stopSelf();
            return START_NOT_STICKY;
        }

        String status = intent != null && intent.hasExtra(EXTRA_STATUS)
                ? intent.getStringExtra(EXTRA_STATUS)
                : getString(R.string.ble_notif_connected);
        if (status == null || status.isEmpty()) status = getString(R.string.ble_notif_connected);

        ensureChannel();
        Notification notification = buildNotification(status);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                : 0;
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type);
            running = true;
        } catch (SecurityException | IllegalStateException ignored) {
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    // Tự động ngắt kết nối BLE và dừng Service khi người dùng vuốt tắt hẳn app khỏi danh sách đa nhiệm.
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        BleSession.get(this).disconnect(R.string.ble_disconnected);
        running = false;
        lastStatus = "";
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        running = false;
        lastStatus = "";
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.ble_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.ble_notif_channel_desc));
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(String statusText) {
        Intent openApp = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, openApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent disconnectIntent = new Intent(this, BleForegroundService.class)
                .setAction(ACTION_DISCONNECT);
        PendingIntent disconnectPending = PendingIntent.getService(
                this, 1, disconnectIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nav_device_filled)
                .setContentTitle(getString(R.string.ble_notif_title))
                .setContentText(statusText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent)
                .addAction(0, getString(R.string.ble_disconnect), disconnectPending)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }
}
