package com.example.smartstudy.device.ble;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.main.MainActivity;

/**
 * Handles gentle phone vibration and high-priority notifications for 4s bad posture
 * alerts and 45-minute stretch reminders (works both foreground and background).
 */
public final class PostureAlertNotifier {
    private static final String ALERT_CHANNEL_ID = "smartstudy_ble_alerts";
    private static final int POSTURE_ALERT_ID = 4103;
    private static final int REMINDER_ALERT_ID = 4104;
    private static final long[] BAD_POSTURE_PATTERN = new long[]{0L, 180L, 90L, 180L};
    private static final long[] REMINDER_PATTERN = new long[]{0L, 260L, 120L, 140L};

    private final Context context;

    public PostureAlertNotifier(Context context) {
        this.context = context.getApplicationContext();
    }

    // Rung 2 nhịp và bắn thông báo mức ưu tiên cao khi người dùng ngồi sai tư thế liên tục quá 4 giây.
    public void notifyBadPosture(PostureEvaluator.Category category) {
        vibrate(BAD_POSTURE_PATTERN);
        if (!canPostNotification()) return;
        ensureChannel();
        int detailRes;
        if (category == PostureEvaluator.Category.LEAN_LEFT) {
            detailRes = R.string.ble_alert_notif_left;
        } else if (category == PostureEvaluator.Category.LEAN_RIGHT) {
            detailRes = R.string.ble_alert_notif_right;
        } else {
            detailRes = R.string.ble_alert_notif_forward;
        }
        postNotification(
                POSTURE_ALERT_ID,
                context.getString(R.string.ble_alert_notif_title),
                context.getString(detailRes));
    }

    // Rung và bắn thông báo nhắc đứng dậy vươn vai sau 45 phút ít vận động.
    public void notifyStretchReminder() {
        vibrate(REMINDER_PATTERN);
        if (!canPostNotification()) return;
        ensureChannel();
        postNotification(
                REMINDER_ALERT_ID,
                context.getString(R.string.ble_reminder_notif_title),
                context.getString(R.string.ble_notif_reminder));
    }

    // Gỡ bỏ thông báo cảnh báo sai tư thế ngay khi người dùng ngồi thẳng lại.
    public void cancelPostureAlert() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(POSTURE_ALERT_ID);
        }
    }

    // Xóa toàn bộ thông báo cảnh báo và nhắc nhở khi ngắt kết nối BLE.
    public void cancelAll() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(POSTURE_ALERT_ID);
            manager.cancel(REMINDER_ALERT_ID);
        }
    }

    private boolean canPostNotification() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    // Tạo NotificationChannel mức IMPORTANCE_HIGH để cảnh báo bật nổi trên màn hình.
    private void ensureChannel() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                ALERT_CHANNEL_ID,
                context.getString(R.string.ble_alert_channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.ble_alert_channel_desc));
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
    }

    private void postNotification(int id, String title, String message) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        Intent openApp = new Intent(context, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context, id, openApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nav_device_filled)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentIntent);
        try {
            manager.notify(id, builder.build());
        } catch (SecurityException ignored) { }
    }

    // Rung điện thoại theo mẫu nhịp thời gian (tương thích cả Android 12+ và bản cũ).
    private void vibrate(long[] pattern) {
        try {
            Vibrator vibrator;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager manager = context.getSystemService(VibratorManager.class);
                vibrator = manager == null ? null : manager.getDefaultVibrator();
            } else {
                vibrator = context.getSystemService(Vibrator.class);
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
            }
        } catch (RuntimeException ignored) { }
    }
}
