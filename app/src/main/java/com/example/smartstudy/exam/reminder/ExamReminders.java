package com.example.smartstudy.exam.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import androidx.core.app.NotificationManagerCompat;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.exam.data.ExamRules;
import com.example.smartstudy.notifications.NotificationInbox;
import com.example.smartstudy.schedule.reminder.ReminderNotifications;
import com.example.smartstudy.schedule.reminder.ScheduleExamReceiver;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Set;

/** Mọi lời gọi chạy trên hàng đợi ReminderCoordinator chung để tránh gửi nhắc lặp. */
public final class ExamReminders {
    private ExamReminders() { }

    public static int sync(Context context, boolean globallyEnabled, boolean canPost, boolean exact) {
        String owner = NotificationInbox.owner(context);
        SharedPreferences preferences = context.getSharedPreferences("exam_reminders", Context.MODE_PRIVATE);
        Set<String> active = new HashSet<>();
        long now = System.currentTimeMillis();
        int upcoming = 0;
        for (Exam exam : new ExamDAO(context).getAll()) {
            String id = String.valueOf(exam.id);
            active.add(id);
            boolean eligible = ExamRules.canRemind(exam, now);
            boolean needsReminder = eligible && !exam.reminderKey().equals(
                    preferences.getString("delivered:" + owner + ":" + id, ""));
            if (needsReminder) upcoming++;
            boolean enabled = globallyEnabled && canPost && !exam.cancelled
                    && !exam.subjectArchived && exam.reminderMinutes != null;
            String signature = exam.reminderKey() + "/" + exam.title + "/" + exam.location + "/" + exam.subjectName;
            if (!enabled || !signature.equals(preferences.getString("signature:" + id, ""))) {
                cancelNotification(context, exam.id);
            }
            if (enabled && needsReminder) {
                setAlarm(context, owner, exam, exact);
            } else cancelAlarm(context, exam.id);
            preferences.edit().putString("signature:" + id, signature).apply();
        }
        Set<String> known = preferences.getStringSet("known", java.util.Collections.emptySet());
        for (String old : known) {
            if (!active.contains(old)) {
                long id = Long.parseLong(old);
                cancelAlarm(context, id);
                cancelNotification(context, id);
                preferences.edit().remove("delivered:" + owner + ":" + old).remove("signature:" + old).apply();
            }
        }
        preferences.edit().putStringSet("known", active).apply();
        return upcoming;
    }

    public static void fire(Context context, String owner, long id, String key) {
        if (!NotificationInbox.isCurrentOwner(context, owner)) return;
        ExamDAO dao = new ExamDAO(context);
        Exam exam = dao.getById(id);
        long now = System.currentTimeMillis();
        if (exam == null || !ExamRules.canRemind(exam, now) || !exam.reminderKey().equals(key)
                || ExamRules.triggerAt(exam) > now || !ReminderNotifications.canPost(context)) return;
        boolean global = new com.example.smartstudy.schedule.data.ScheduleDAO(context).getCalendarData().remindersEnabled;
        if (!global) return;
        SharedPreferences preferences = context.getSharedPreferences("exam_reminders", Context.MODE_PRIVATE);
        String ledgerKey = "delivered:" + owner + ":" + id;
        if (key.equals(preferences.getString(ledgerKey, ""))) return;
        ReminderNotifications.createChannel(context);
        ZoneId zone = ZoneId.of(dao.timeZone());
        String body = exam.title + " · " + Instant.ofEpochMilli(exam.startsAt).atZone(zone)
                .format(DateTimeFormatter.ofPattern("HH:mm, dd/MM/yyyy")) + " · "
                + (exam.location == null || exam.location.trim().isEmpty()
                ? context.getString(R.string.exam_no_location) : exam.location) + " · " + zone.getId();
        String title = context.getString(R.string.exam_notification_title, exam.subjectName);
        if (NotificationInbox.send(context, owner, NotificationInbox.Kind.EXAM, key, id, exam.startsAt,
                title, body, now, ReminderNotifications.CHANNEL, "exam:" + id, true)) {
            preferences.edit().putString(ledgerKey, key).apply();
        }
    }

    private static Intent alarmIntent(Context context, long id) {
        return new Intent(context, ScheduleExamReceiver.class)
                .setAction("com.example.smartstudy.EXAM_REMINDER")
                .setData(Uri.parse("smartstudy://exam-reminder/" + id));
    }
    private static void setAlarm(Context context, String owner, Exam exam, boolean exact) {
        Intent intent = alarmIntent(context, exam.id).putExtra("exam_id", exam.id).putExtra("key", exam.reminderKey())
                .putExtra(NotificationInbox.EXTRA_OWNER, owner);
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        long trigger = Math.max(ExamRules.triggerAt(exam), System.currentTimeMillis() + 1000);
        if (exact) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
                return;
            } catch (SecurityException revoked) { /* Quyền vừa bị thu hồi, dùng nhắc không chính xác. */ }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
    }
    private static void cancelAlarm(Context context, long id) {
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, alarmIntent(context, id),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pending != null) {
            context.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
    }
    private static void cancelNotification(Context context, long id) {
        NotificationManagerCompat.from(context).cancel("exam:" + id, 0);
    }
}
