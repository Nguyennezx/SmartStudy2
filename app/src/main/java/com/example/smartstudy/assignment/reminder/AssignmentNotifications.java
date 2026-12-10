package com.example.smartstudy.assignment.reminder;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.assignment.ui.AssignmentEditActivity;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Quản lý kênh và thông báo nhắc hạn bài tập. */
public final class AssignmentNotifications {
    public static final String CHANNEL_ID = "assignment_deadlines";
    private static final DateTimeFormatter DUE_FORMATTER =
            DateTimeFormatter.ofPattern("HH:mm, dd/MM/yyyy", new Locale("vi", "VN"));

    private AssignmentNotifications() {
    }

    public static void createChannel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.assignment_notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.assignment_notification_channel_desc));
        manager.createNotificationChannel(channel);
    }

    public static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    public static boolean canUseExactAlarms(Context context) {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        return manager != null && manager.canScheduleExactAlarms();
    }

    public static boolean showDeadlineNotification(Context context, Assignment assignment, ZoneId zone) {
        if (!canPost(context) || assignment.getDueAtMs() == null) {
            return false;
        }
        createChannel(context);

        String dueText = Instant.ofEpochMilli(assignment.getDueAtMs())
                .atZone(zone)
                .format(DUE_FORMATTER);
        String title = context.getString(R.string.assignment_notification_title, assignment.getTitle());
        String body = context.getString(
                R.string.assignment_notification_body,
                assignment.getSubjectName(),
                dueText);

        Intent openIntent = new Intent(context, AssignmentEditActivity.class)
                .setData(Uri.parse("smartstudy://assignment-open/" + assignment.getId()))
                .putExtra(AssignmentEditActivity.EXTRA_ASSIGNMENT_ID, assignment.getId());
        PendingIntent contentIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_schedule_notification)
                .setColor(ContextCompat.getColor(context, R.color.PeriwinkleBlue))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH);

        try {
            NotificationManagerCompat.from(context)
                    .notify(tag(assignment.getId()), 0, builder.build());
            return true;
        } catch (SecurityException permissionRevoked) {
            return false;
        }
    }

    public static void cancelForAssignment(Context context, long assignmentId) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        String targetTag = tag(assignmentId);
        for (StatusBarNotification notification : manager.getActiveNotifications()) {
            if (targetTag.equals(notification.getTag())) {
                manager.cancel(notification.getTag(), notification.getId());
            }
        }
    }

    private static String tag(long assignmentId) {
        return "assignment:" + assignmentId;
    }
}
