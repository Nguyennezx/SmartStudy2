package com.example.smartstudy.assignment.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Khôi phục alarm nhắc hạn bài tập sau khi khởi động lại, đổi giờ hoặc cập nhật app. */
public class AssignmentRestoreReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        AssignmentReminderCoordinator.fromSystem(context, pending::finish);
    }
}
