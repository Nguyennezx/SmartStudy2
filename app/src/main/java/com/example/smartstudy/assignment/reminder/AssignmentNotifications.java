package com.example.smartstudy.assignment.reminder;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.notifications.NotificationInbox;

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

    public static boolean showDeadlineNotification(Context context, String owner, Assignment assignment, ZoneId zone) {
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

        return NotificationInbox.send(context, owner, NotificationInbox.Kind.ASSIGNMENT,
                assignment.reminderKey(), assignment.getId(), assignment.getDueAtMs(), title, body,
                System.currentTimeMillis(), CHANNEL_ID, tag(assignment.getId()), true);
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
