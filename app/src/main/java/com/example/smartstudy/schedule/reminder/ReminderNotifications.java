package com.example.smartstudy.schedule.reminder;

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
import com.example.smartstudy.notifications.NotificationInbox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class ReminderNotifications {
    public static final String CHANNEL = "schedule_lessons";

    private ReminderNotifications() {
    }

    public static void createChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                context.getString(R.string.reminder_channel_name), NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.reminder_channel_description));
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    public static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false;
        }
        NotificationChannel channel = context.getSystemService(NotificationManager.class)
                .getNotificationChannel(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    public static boolean canUseExactAlarms(Context context) {
        return Build.VERSION.SDK_INT < 31
                || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static boolean post(Context context, String owner, ReminderPlan plan, long now) {
        if (!canPost(context)) {
            return false;
        }
        ZoneId zone = ZoneId.of(plan.schedule.getTimeZoneId());
        DateTimeFormatter format = DateTimeFormatter.ofPattern("HH:mm, dd/MM").withZone(zone);
        String room = plan.room == null || plan.room.trim().isEmpty()
                ? context.getString(R.string.schedule_no_room) : plan.room;
        String body = format.format(Instant.ofEpochMilli(plan.startMillis)) + " · " + room
                + " · " + zone.getId();
        String title = context.getString(now < plan.startMillis
                ? R.string.reminder_upcoming_title : R.string.reminder_started_title,
                plan.schedule.getSubjectName());
        return NotificationInbox.send(context, owner, NotificationInbox.Kind.LESSON, plan.key(),
                plan.schedule.getId(), plan.startMillis, title, body, now, CHANNEL, tag(plan), true);
    }

    private static String tag(ReminderPlan plan) {
        return "schedule:" + plan.schedule.getId() + ":" + plan.key();
    }

    static void cancelForSchedule(Context context, long id) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        String prefix = "schedule:" + id + ":";
        for (StatusBarNotification notification : manager.getActiveNotifications()) {
            if (notification.getTag() != null && notification.getTag().startsWith(prefix)) {
                manager.cancel(notification.getTag(), notification.getId());
            }
        }
    }
}
