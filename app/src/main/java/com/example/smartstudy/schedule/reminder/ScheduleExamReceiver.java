package com.example.smartstudy.schedule.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.example.smartstudy.notifications.NotificationInbox;

/** C8: receiver nhận alarm, goAsync cho phép đọc lại SQLite ở luồng nền. */
public final class ScheduleExamReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        ReminderCoordinator.onExamAlarm(context, intent.getStringExtra(NotificationInbox.EXTRA_OWNER),
                intent.getLongExtra("exam_id", -1),
                intent.getStringExtra("key"), pending::finish);
    }
}
