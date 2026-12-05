package com.example.smartstudy.exam.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.exam.data.ExamRules;
import com.example.smartstudy.exam.ui.ExamDetailActivity;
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
        SharedPreferences preferences = context.getSharedPreferences("exam_reminders", Context.MODE_PRIVATE);
        Set<String> active = new HashSet<>();
        long now = System.currentTimeMillis();
        int upcoming = 0;
        for (Exam exam : new ExamDAO(context).getAll()) {
            String id = String.valueOf(exam.id);
            active.add(id);
            boolean eligible = ExamRules.canRemind(exam, now);
            boolean needsReminder = eligible && !exam.reminderKey().equals(preferences.getString("delivered:" + id, ""));
            if (needsReminder) upcoming++;
            boolean enabled = globallyEnabled && canPost && !exam.cancelled
                    && !exam.subjectArchived && exam.reminderMinutes != null;
            String signature = exam.reminderKey() + "/" + exam.title + "/" + exam.location + "/" + exam.subjectName;
            if (!enabled || !signature.equals(preferences.getString("signature:" + id, ""))) {
                cancelNotification(context, exam.id);
            }
            if (enabled && needsReminder) {
                setAlarm(context, exam, exact);
            } else cancelAlarm(context, exam.id);
            preferences.edit().putString("signature:" + id, signature).apply();
        }
        Set<String> known = preferences.getStringSet("known", java.util.Collections.emptySet());
        for (String old : known) {
            if (!active.contains(old)) {
                long id = Long.parseLong(old);
                cancelAlarm(context, id);
                cancelNotification(context, id);
                preferences.edit().remove("delivered:" + old).remove("signature:" + old).apply();
            }
        }
        preferences.edit().putStringSet("known", active).apply();
        return upcoming;
    }

    public static void fire(Context context, long id, String key) {
        ExamDAO dao = new ExamDAO(context);
        Exam exam = dao.getById(id);
        long now = System.currentTimeMillis();
        if (exam == null || !ExamRules.canRemind(exam, now) || !exam.reminderKey().equals(key)
                || ExamRules.triggerAt(exam) > now || !ReminderNotifications.canPost(context)) return;
        boolean global = new com.example.smartstudy.schedule.data.ScheduleDAO(context).getCalendarData().remindersEnabled;
        if (!global) return;
        SharedPreferences preferences = context.getSharedPreferences("exam_reminders", Context.MODE_PRIVATE);
        if (key.equals(preferences.getString("delivered:" + id, ""))) return;
        ReminderNotifications.createChannel(context);
        ZoneId zone = ZoneId.of(dao.timeZone());
        String body = exam.title + " · " + Instant.ofEpochMilli(exam.startsAt).atZone(zone)
                .format(DateTimeFormatter.ofPattern("HH:mm, dd/MM/yyyy")) + " · "
                + (exam.location == null || exam.location.trim().isEmpty()
                ? context.getString(R.string.exam_no_location) : exam.location) + " · " + zone.getId();
        Intent intent = new Intent(context, ExamDetailActivity.class)
                .setData(Uri.parse("smartstudy://exam-detail/" + id))
                .putExtra(ExamDetailActivity.EXTRA_ID, id);
        PendingIntent open = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, ReminderNotifications.CHANNEL)
                .setSmallIcon(R.drawable.ic_schedule_notification)
                .setColor(ContextCompat.getColor(context, R.color.PeriwinkleBlue))
                .setContentTitle(context.getString(R.string.exam_notification_title, exam.subjectName))
                .setContentText(body).setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH);
        try {
            NotificationManagerCompat.from(context).notify("exam:" + id, 0, notification.build());
        } catch (SecurityException permissionRevoked) {
            // Quyền có thể bị thu hồi sau lần kiểm tra. Giữ nhắc thi ở trạng thái chưa gửi.
            return;
        }
        preferences.edit().putString("delivered:" + id, key).apply();
    }

    private static Intent alarmIntent(Context context, long id) {
        return new Intent(context, ScheduleExamReceiver.class)
                .setAction("com.example.smartstudy.EXAM_REMINDER")
                .setData(Uri.parse("smartstudy://exam-reminder/" + id));
    }
    private static void setAlarm(Context context, Exam exam, boolean exact) {
        Intent intent = alarmIntent(context, exam.id).putExtra("exam_id", exam.id).putExtra("key", exam.reminderKey());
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
