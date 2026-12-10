package com.example.smartstudy.study.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.core.database.DatabaseHelper;

/** DAO đọc và cập nhật cấu hình thời lượng học tập trên dòng id = 1 của app_settings. */
public final class StudySettingsDAO {
    private final DatabaseHelper helper;

    public StudySettingsDAO(Context context) {
        this.helper = DatabaseHelper.getInstance(context);
    }

    public StudySettingsDAO(DatabaseHelper helper) {
        this.helper = helper;
    }

    public StudySettings getSettings() {
        String sql = "SELECT focus_minutes, short_break_minutes, long_break_minutes, "
                + "cycles_before_long_break, daily_goal_minutes, time_zone_id "
                + "FROM app_settings WHERE id = 1";
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(sql, null)) {
            if (cursor.moveToFirst()) {
                String zone = cursor.getString(5);
                return new StudySettings(
                        cursor.getInt(0),
                        cursor.getInt(1),
                        cursor.getInt(2),
                        cursor.getInt(3),
                        cursor.getInt(4),
                        (zone == null || zone.trim().isEmpty())
                                ? StudySettings.DEFAULT_TIME_ZONE_ID
                                : zone.trim());
            }
        }
        return StudySettings.defaults();
    }

    public void saveStudySettings(
            int focusMinutes,
            int shortBreakMinutes,
            int longBreakMinutes,
            int cyclesBeforeLongBreak,
            int dailyGoalMinutes) {
        StudyRules.validateSettings(
                focusMinutes, shortBreakMinutes, longBreakMinutes, cyclesBeforeLongBreak, dailyGoalMinutes);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            long createdAtMs;
            try (Cursor cursor = db.rawQuery(
                    "SELECT created_at_ms FROM app_settings WHERE id = 1", null)) {
                if (!cursor.moveToFirst()) {
                    throw new IllegalStateException("Không tìm thấy cấu hình mặc định trong app_settings.");
                }
                createdAtMs = cursor.getLong(0);
            }

            long now = Math.max(createdAtMs, System.currentTimeMillis());
            ContentValues values = new ContentValues();
            values.put("focus_minutes", focusMinutes);
            values.put("short_break_minutes", shortBreakMinutes);
            values.put("long_break_minutes", longBreakMinutes);
            values.put("cycles_before_long_break", cyclesBeforeLongBreak);
            values.put("daily_goal_minutes", dailyGoalMinutes);
            values.put("updated_at_ms", now);

            if (db.update("app_settings", values, "id = 1", null) != 1) {
                throw new IllegalStateException("Không thể cập nhật cài đặt học tập.");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
