package com.example.smartstudy.study.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.example.smartstudy.notifications.NotificationInbox;

public final class PomodoroAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        long deadline = intent.getLongExtra(PomodoroReminders.EXTRA_DEADLINE, 0);
        boolean followUp = intent.getBooleanExtra(PomodoroReminders.EXTRA_FOLLOW_UP, false);
        PendingResult pending = goAsync();
        NotificationInbox.runInBackground(() -> {
            try {
                PomodoroReminders.onAlarm(context, deadline, followUp);
            } catch (RuntimeException failure) {
                Log.w("PomodoroReminder", "Không xử lý được báo giờ", failure);
            } finally {
                pending.finish();
            }
        });
    }
}
