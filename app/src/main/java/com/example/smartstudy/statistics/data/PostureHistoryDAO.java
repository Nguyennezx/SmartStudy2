package com.example.smartstudy.statistics.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.core.database.DatabaseHelper;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** SQLite DAO for reading and checkpointing SmartStudy-BLE posture sessions on shared DatabaseHelper. */
public final class PostureHistoryDAO {
    static final String TABLE_SESSIONS = "posture_sessions";
    private final DatabaseHelper helper;

    public PostureHistoryDAO(Context context) {
        this(DatabaseHelper.getInstance(context));
    }

    public PostureHistoryDAO(DatabaseHelper helper) {
        this.helper = helper;
    }

    // Chèn mới (existingId <= 0) hoặc cập nhật đè dòng phiên đo hiện tại trong bảng SQLite posture_sessions.
    public synchronized long upsertSession(
            long existingId,
            long startedAtMs,
            long endedAtMs,
            long trackedSeconds,
            long goodSeconds,
            long badSeconds,
            long forwardSeconds,
            long leftSeconds,
            long rightSeconds,
            int alertCount,
            String deviceName) {
        if (trackedSeconds <= 0L) return existingId;
        long safeStart = Math.max(0L, startedAtMs > 0L ? startedAtMs : endedAtMs);
        long safeEnd = Math.max(safeStart, endedAtMs);
        String dayKey = Instant.ofEpochMilli(safeStart)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toString();

        ContentValues values = new ContentValues();
        values.put("day_key", dayKey);
        values.put("started_at_ms", safeStart);
        values.put("ended_at_ms", safeEnd);
        values.put("tracked_seconds", trackedSeconds);
        values.put("good_seconds", Math.min(trackedSeconds, Math.max(0L, goodSeconds)));
        values.put("bad_seconds", Math.min(trackedSeconds, Math.max(0L, badSeconds)));
        values.put("forward_seconds", Math.max(0L, forwardSeconds));
        values.put("left_seconds", Math.max(0L, leftSeconds));
        values.put("right_seconds", Math.max(0L, rightSeconds));
        values.put("alert_count", Math.max(0, alertCount));
        values.put("device_name", deviceName == null || deviceName.trim().isEmpty()
                ? "SmartStudy-BLE" : deviceName.trim());

        SQLiteDatabase db = helper.getWritableDatabase();
        if (existingId > 0L) {
            int updated = db.update(
                    TABLE_SESSIONS,
                    values,
                    "id = ?",
                    new String[]{String.valueOf(existingId)});
            if (updated > 0) return existingId;
        }
        return db.insert(TABLE_SESSIONS, null, values);
    }

    // Truy vấn danh sách các phiên tư thế trong khoảng ngày [startDayKey..endDayKey], sắp xếp mới nhất trước.
    public synchronized List<PostureSessionRecord> getSessionsBetween(String startDayKey, String endDayKey) {
        List<PostureSessionRecord> result = new ArrayList<>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor cursor = db.query(
                TABLE_SESSIONS,
                null,
                "day_key >= ? AND day_key <= ?",
                new String[]{startDayKey, endDayKey},
                null,
                null,
                "started_at_ms DESC")) {
            int idIdx = cursor.getColumnIndexOrThrow("id");
            int dayIdx = cursor.getColumnIndexOrThrow("day_key");
            int startIdx = cursor.getColumnIndexOrThrow("started_at_ms");
            int endIdx = cursor.getColumnIndexOrThrow("ended_at_ms");
            int trackedIdx = cursor.getColumnIndexOrThrow("tracked_seconds");
            int goodIdx = cursor.getColumnIndexOrThrow("good_seconds");
            int badIdx = cursor.getColumnIndexOrThrow("bad_seconds");
            int forwardIdx = cursor.getColumnIndexOrThrow("forward_seconds");
            int leftIdx = cursor.getColumnIndexOrThrow("left_seconds");
            int rightIdx = cursor.getColumnIndexOrThrow("right_seconds");
            int alertIdx = cursor.getColumnIndexOrThrow("alert_count");
            int deviceIdx = cursor.getColumnIndexOrThrow("device_name");
            while (cursor.moveToNext()) {
                result.add(new PostureSessionRecord(
                        cursor.getLong(idIdx),
                        cursor.getString(dayIdx),
                        cursor.getLong(startIdx),
                        cursor.getLong(endIdx),
                        cursor.getLong(trackedIdx),
                        cursor.getLong(goodIdx),
                        cursor.getLong(badIdx),
                        cursor.getLong(forwardIdx),
                        cursor.getLong(leftIdx),
                        cursor.getLong(rightIdx),
                        cursor.getInt(alertIdx),
                        cursor.getString(deviceIdx)));
            }
        }
        return result;
    }

    // Xóa toàn bộ các dòng trong bảng posture_sessions.
    public synchronized void clearAll() {
        helper.getWritableDatabase().delete(TABLE_SESSIONS, null, null);
    }
}
