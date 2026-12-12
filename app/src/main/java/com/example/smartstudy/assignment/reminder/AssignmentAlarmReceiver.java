package com.example.smartstudy.assignment.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.example.smartstudy.notifications.NotificationInbox;

/** Receiver nhận sự kiện AlarmManager khi tới mốc nhắc hạn bài tập. */
public class AssignmentAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        long id = intent.getLongExtra(AssignmentReminderCoordinator.EXTRA_ID, -1L);
        String key = intent.getStringExtra(AssignmentReminderCoordinator.EXTRA_KEY);
        AssignmentReminderCoordinator.onAlarm(context, intent.getStringExtra(NotificationInbox.EXTRA_OWNER),
                id, key, pending::finish);
    }
}
