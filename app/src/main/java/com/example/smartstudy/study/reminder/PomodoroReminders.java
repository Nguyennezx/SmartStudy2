package com.example.smartstudy.study.reminder;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.notifications.NotificationInbox;
import com.example.smartstudy.schedule.reminder.ReminderNotifications;
import com.example.smartstudy.study.data.StudySession;
import com.example.smartstudy.study.data.StudySessionDAO;

import java.util.Objects;

/** Keeps the phase-end alarm independent of the running ViewModel. */
public final class PomodoroReminders {
    private static final String CHANNEL = "pomodoro_phases";
    private static final String PREFS = "pomodoro_alarms";
    static final String EXTRA_DEADLINE = "deadline";
    static final String EXTRA_FOLLOW_UP = "follow_up";

    private PomodoroReminders() {}

    public static boolean canPost(Context context) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false;
        NotificationChannel channel = context.getSystemService(NotificationManager.class)
                .getNotificationChannel(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    public static synchronized void arm(Context context, String owner, StudySession session,
                                        long deadline, boolean focus, int breakSeconds) {
        Plan previous = read(context);
        if (previous != null && previous.sessionId == session.getId()
                && previous.startedAt == session.getStartedAtMs() && previous.deadline == deadline
                && previous.owner.equals(owner) && previous.focus == focus) return;

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("owner", owner)
                .putLong("session", session.getId())
                .putLong("started", session.getStartedAtMs())
                .putLong(EXTRA_DEADLINE, deadline)
                .putBoolean("focus", focus)
                .putInt("focus_seconds", session.getFocusBlockSeconds())
                .putInt("break_seconds", breakSeconds)
                .apply();
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        try {
            if (focus) schedule(context, alarms, deadline + breakSeconds * 1000L, true);
            else alarms.cancel(alarm(context, 0, true));
            schedule(context, alarms, deadline, false);
        } catch (RuntimeException error) {
            Log.w("PomodoroReminder", "Không đặt được báo giờ cho phiên học", error);
        }
    }

    private static void schedule(Context context, AlarmManager alarms, long deadline, boolean followUp) {
        PendingIntent pending = alarm(context, deadline, followUp);
        if (ReminderNotifications.canUseExactAlarms(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending);
                return;
            } catch (SecurityException permissionRevoked) {
                // Android can revoke exact alarms between the check and scheduling.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending);
    }

    private static PendingIntent alarm(Context context, long deadline, boolean followUp) {
        Intent intent = new Intent(context, PomodoroAlarmReceiver.class)
                .putExtra(EXTRA_DEADLINE, deadline)
                .putExtra(EXTRA_FOLLOW_UP, followUp);
        return PendingIntent.getBroadcast(context, followUp ? 1 : 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static synchronized void cancel(Context context, String owner) {
        Plan plan = read(context);
        if (plan == null || !plan.owner.equals(owner)) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
        try {
            AlarmManager alarms = context.getSystemService(AlarmManager.class);
            alarms.cancel(alarm(context, 0, false));
            alarms.cancel(alarm(context, 0, true));
        } catch (RuntimeException failure) {
            Log.w("PomodoroReminder", "Không hủy được báo giờ cũ", failure);
        }
    }

    /** The ViewModel also records a phase boundary when its clock is running. */
    public static void completePhases(Context context, String owner) {
        Plan plan = read(context);
        if (plan == null || !plan.owner.equals(owner)) return;
        long now = SystemClock.elapsedRealtime();
        NotificationInbox.runInBackground(() -> {
            if (now >= plan.deadline) sendSafely(context, plan, false);
            if (plan.focus && now >= plan.followUpDeadline()) sendSafely(context, plan, true);
        });
    }

    static void onAlarm(Context context, long deadline, boolean followUp) {
        Plan plan = read(context);
        if (plan == null || !NotificationInbox.isCurrentOwner(context, plan.owner)
                || (followUp && !plan.focus) || deadline != plan.deadline(followUp)
                || deadline > SystemClock.elapsedRealtime()) return;
        StudySession active = new StudySessionDAO(context).getActiveSession();
        if (active == null || !active.isRunning() || active.getId() != plan.sessionId
                || !Objects.equals(active.getStartedAtMs(), plan.startedAt)) return;
        if (followUp) sendSafely(context, plan, false);
        sendSafely(context, plan, followUp);
    }

    private static void sendSafely(Context context, Plan plan, boolean followUp) {
        try {
            if (!NotificationInbox.isCurrentOwner(context, plan.owner)) return;
            boolean focusEnded = plan.focus && !followUp;
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    context.getString(R.string.pomodoro_notification_channel), NotificationManager.IMPORTANCE_HIGH));
            String title = focusEnded
                    ? context.getString(R.string.pomodoro_focus_ended, plan.focusSeconds / 60)
                    : context.getString(R.string.pomodoro_break_ended);
            String body = focusEnded
                    ? context.getString(R.string.pomodoro_break_starts, plan.breakSeconds / 60)
                    : context.getString(R.string.pomodoro_focus_starts);
            long deadline = plan.deadline(followUp);
            String event = plan.sessionId + "/" + plan.startedAt + "/" + deadline + "/" + focusEnded;
            long receivedAt = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - deadline);
            NotificationInbox.send(context, plan.owner, NotificationInbox.Kind.POMODORO, event,
                    plan.sessionId, plan.startedAt, title, body, receivedAt,
                    CHANNEL, "pomodoro:" + event, canPost(context));
        } catch (RuntimeException failure) {
            Log.w("PomodoroReminder", "Không lưu được thông báo phiên học", failure);
        }
    }

    private static synchronized Plan read(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(EXTRA_DEADLINE)) return null;
        return new Plan(prefs.getString("owner", ""), prefs.getLong("session", 0),
                prefs.getLong("started", 0), prefs.getLong(EXTRA_DEADLINE, 0), prefs.getBoolean("focus", false),
                prefs.getInt("focus_seconds", 0), prefs.getInt("break_seconds", 0));
    }

    private static final class Plan {
        final String owner;
        final long sessionId, startedAt, deadline;
        final boolean focus;
        final int focusSeconds, breakSeconds;

        Plan(String owner, long sessionId, long startedAt, long deadline, boolean focus,
             int focusSeconds, int breakSeconds) {
            this.owner = owner;
            this.sessionId = sessionId;
            this.startedAt = startedAt;
            this.deadline = deadline;
            this.focus = focus;
            this.focusSeconds = focusSeconds;
            this.breakSeconds = breakSeconds;
        }

        long followUpDeadline() { return deadline + breakSeconds * 1000L; }
        long deadline(boolean followUp) { return followUp ? followUpDeadline() : deadline; }
    }
}
