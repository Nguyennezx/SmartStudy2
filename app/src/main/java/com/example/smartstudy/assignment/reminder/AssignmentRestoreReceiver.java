package com.example.smartstudy.assignment.reminder;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Khôi phục alarm nhắc hạn bài tập sau khi khởi động lại, đổi giờ hoặc cập nhật app. */
public class AssignmentRestoreReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !isExpectedAction(intent.getAction())) {
            return;
        }
        PendingResult pending = goAsync();
        AssignmentReminderCoordinator.fromSystem(context, pending::finish);
    }

    private static boolean isExpectedAction(String action) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            return true;
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action);
    }
}
