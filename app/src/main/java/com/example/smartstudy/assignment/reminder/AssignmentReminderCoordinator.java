package com.example.smartstudy.assignment.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.assignment.data.AssignmentDAO;
import com.example.smartstudy.assignment.data.AssignmentRules;
import com.example.smartstudy.notifications.NotificationInbox;

import java.time.ZoneId;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Hàng đợi nền đồng bộ AlarmManager và sổ nhắc đã gửi cho bài tập. */
public final class AssignmentReminderCoordinator {
    private static final String TAG = "AssignmentReminder";
    private static final String PREFS_NAME = "assignment_reminders";
    private static final String KEY_KNOWN = "known";
    private static final String PREFIX_DELIVERED = "delivered:";
    private static final String PREFIX_SIGNATURE = "signature:";
    private static final String ACTION_REMINDER = "com.example.smartstudy.ASSIGNMENT_REMINDER";

    static final String EXTRA_ID = "assignment_id";
    static final String EXTRA_KEY = "assignment_reminder_key";

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();

    private AssignmentReminderCoordinator() {
    }

    public static void refresh(Context context) {
        Context app = context.getApplicationContext();
        executor.execute(() -> safeSync(app));
    }

    public static void assignmentChanged(Context context, long id) {
        Context app = context.getApplicationContext();
        executor.execute(() -> {
            try {
                cancelAlarm(app, id);
                AssignmentNotifications.cancelForAssignment(app, id);
            } catch (Exception error) {
                Log.e(TAG, "Không hủy được nhắc cũ", error);
            }
            safeSync(app);
        });
    }

    public static void assignmentDeleted(Context context, long id) {
        Context app = context.getApplicationContext();
        executor.execute(() -> {
            try {
                cancelAlarm(app, id);
                AssignmentNotifications.cancelForAssignment(app, id);
                SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                String idStr = String.valueOf(id);
                prefs.edit()
                        .remove(PREFIX_DELIVERED + NotificationInbox.owner(app) + ":" + idStr)
                        .remove(PREFIX_SIGNATURE + idStr)
                        .apply();
            } catch (Exception error) {
                Log.e(TAG, "Không dọn được nhắc sau khi xóa", error);
            }
            safeSync(app);
        });
    }

    static void fromSystem(Context context, Runnable completion) {
        Context app = context.getApplicationContext();
        executor.execute(() -> {
            try {
                safeSync(app);
            } finally {
                completion.run();
            }
        });
    }

    static void onAlarm(Context context, String owner, long id, String key, Runnable completion) {
        Context app = context.getApplicationContext();
        executor.execute(() -> {
            try {
                if (!NotificationInbox.isCurrentOwner(app, owner)) {
                    safeSync(app);
                    return;
                }
                if (id <= 0 || key == null || key.isEmpty()) {
                    return;
                }
                AssignmentDAO dao = new AssignmentDAO(app);
                if (!dao.isRemindersEnabled() || !AssignmentNotifications.canPost(app)) {
                    return;
                }
                Assignment assignment = dao.getById(id);
                long now = System.currentTimeMillis();
                if (assignment == null
                        || !AssignmentRules.shouldScheduleReminder(assignment, now)
                        || !key.equals(assignment.reminderKey())) {
                    return;
                }
                Long triggerMs = AssignmentRules.computeReminderTriggerMs(assignment);
                if (triggerMs == null || triggerMs > now) {
                    return;
                }
                SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                String idStr = String.valueOf(id);
                String ledgerKey = PREFIX_DELIVERED + owner + ":" + idStr;
                if (key.equals(prefs.getString(ledgerKey, ""))) {
                    return;
                }
                ZoneId zone = safeZone(dao.getTimeZoneId());
                if (AssignmentNotifications.showDeadlineNotification(app, owner, assignment, zone)) {
                    prefs.edit().putString(ledgerKey, key).apply();
                }
            } catch (Exception error) {
                Log.e(TAG, "Lỗi khi phát nhắc hạn bài tập", error);
            } finally {
                completion.run();
            }
        });
    }

    private static void safeSync(Context app) {
        try {
            sync(app);
        } catch (Exception error) {
            Log.e(TAG, "Không đồng bộ được nhắc hạn bài tập", error);
        }
    }

    private static void sync(Context app) {
        String owner = NotificationInbox.owner(app);
        AssignmentNotifications.createChannel(app);
        AssignmentDAO dao = new AssignmentDAO(app);
        boolean globallyEnabled = dao.isRemindersEnabled();
        boolean canPost = AssignmentNotifications.canPost(app);
        boolean exact = AssignmentNotifications.canUseExactAlarms(app);

        SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        Set<String> activeIds = new HashSet<>();
        long now = System.currentTimeMillis();

        for (Assignment assignment : dao.getAll()) {
            String idStr = String.valueOf(assignment.getId());
            activeIds.add(idStr);

            boolean eligible = AssignmentRules.shouldScheduleReminder(assignment, now);
            String key = assignment.reminderKey();
            boolean alreadyDelivered = key.equals(prefs.getString(PREFIX_DELIVERED + owner + ":" + idStr, ""));
            boolean enabled = globallyEnabled && canPost && eligible && !alreadyDelivered;

            String signature = key + "/" + assignment.getStatus() + "/"
                    + assignment.getTitle() + "/" + assignment.getSubjectName();
            String oldSignature = prefs.getString(PREFIX_SIGNATURE + idStr, "");
            if (!globallyEnabled || !canPost || !signature.equals(oldSignature)) {
                AssignmentNotifications.cancelForAssignment(app, assignment.getId());
            }

            if (enabled) {
                Long triggerMs = AssignmentRules.computeReminderTriggerMs(assignment);
                if (triggerMs != null) {
                    setAlarm(app, owner, assignment.getId(), key, triggerMs, exact);
                } else {
                    cancelAlarm(app, assignment.getId());
                }
            } else {
                cancelAlarm(app, assignment.getId());
            }
            editor.putString(PREFIX_SIGNATURE + idStr, signature);
        }

        Set<String> known = prefs.getStringSet(KEY_KNOWN, Collections.emptySet());
        for (String oldId : known) {
            if (!activeIds.contains(oldId)) {
                try {
                    long parsedId = Long.parseLong(oldId);
                    cancelAlarm(app, parsedId);
                    AssignmentNotifications.cancelForAssignment(app, parsedId);
                } catch (NumberFormatException ignored) {
                }
                editor.remove(PREFIX_DELIVERED + owner + ":" + oldId);
                editor.remove(PREFIX_SIGNATURE + oldId);
            }
        }
        editor.putStringSet(KEY_KNOWN, activeIds);
        editor.apply();
    }

    private static Intent alarmIntent(Context context, long id) {
        return new Intent(context, AssignmentAlarmReceiver.class)
                .setAction(ACTION_REMINDER)
                .setData(Uri.parse("smartstudy://assignment-reminder/" + id));
    }

    private static void setAlarm(Context context, String owner, long id, String key, long triggerMs, boolean exact) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (manager == null) {
            return;
        }
        Intent intent = alarmIntent(context, id)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_KEY, key)
                .putExtra(NotificationInbox.EXTRA_OWNER, owner);
        PendingIntent pending = PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long clampedTrigger = Math.max(triggerMs, System.currentTimeMillis() + 1000L);
        if (exact) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, clampedTrigger, pending);
                return;
            } catch (SecurityException revoked) {
                // Quyền exact alarm có thể bị thu hồi; dùng lịch nhắc thông thường.
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, clampedTrigger, pending);
    }

    private static void cancelAlarm(Context context, long id) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (manager == null) {
            return;
        }
        PendingIntent pending = PendingIntent.getBroadcast(
                context,
                0,
                alarmIntent(context, id),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pending != null) {
            manager.cancel(pending);
            pending.cancel();
        }
    }

    private static ZoneId safeZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (Exception ignored) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }
}
