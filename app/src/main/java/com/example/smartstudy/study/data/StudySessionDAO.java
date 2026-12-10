package com.example.smartstudy.study.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.core.database.DatabaseHelper;

import java.util.ArrayList;
import java.util.List;

/** DAO quản lý vòng đời phiên học trong study_sessions và chốt sự kiện posture_events. */
public final class StudySessionDAO {
    public static final String DEFAULT_GENERAL_SUBJECT_NAME = "Tự học";

    private static final String BASE_SELECT =
            "SELECT ss.*, sub.name AS subject_name, sub.color_hex AS subject_color_hex, "
                    + "sub.is_archived AS subject_archived "
                    + "FROM study_sessions ss "
                    + "JOIN subjects sub ON sub.id = ss.subject_id ";

    private final DatabaseHelper helper;

    public StudySessionDAO(Context context) {
        this.helper = DatabaseHelper.getInstance(context);
    }

    public StudySessionDAO(DatabaseHelper helper) {
        this.helper = helper;
    }

    public StudySession getActiveSession() {
        String sql = BASE_SELECT
                + "WHERE ss.status IN ('running','paused') "
                + "ORDER BY ss.id DESC LIMIT 1";
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(sql, null)) {
            if (cursor.moveToFirst()) {
                return readRow(cursor);
            }
        }
        return null;
    }

    public StudySession getById(long id) {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                BASE_SELECT + "WHERE ss.id = ?",
                new String[]{String.valueOf(id)})) {
            if (cursor.moveToFirst()) {
                return readRow(cursor);
            }
        }
        return null;
    }

    public List<StudySession> getRecentFinished(int limit) {
        List<StudySession> result = new ArrayList<>();
        String sql = BASE_SELECT
                + "WHERE ss.status IN ('completed','interrupted','cancelled') "
                + "ORDER BY COALESCE(ss.ended_at_ms, ss.updated_at_ms) DESC, ss.id DESC "
                + (limit > 0 ? "LIMIT ?" : "");
        String[] args = limit > 0 ? new String[]{String.valueOf(limit)} : null;
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                result.add(readRow(cursor));
            }
        }
        return result;
    }

    public long getTodayFocusSeconds(long dayStartMs, long dayEndMs) {
        String sql = "SELECT COALESCE(SUM(focus_seconds), 0) FROM study_sessions "
                + "WHERE started_at_ms >= ? AND started_at_ms < ?";
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                sql, new String[]{String.valueOf(dayStartMs), String.valueOf(dayEndMs)})) {
            if (cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        }
        return 0L;
    }

    public StudySession startSession(
            long subjectId,
            String goal,
            String mode,
            int plannedFocusSeconds,
            StudySettings settings) {
        StudyRules.validateStartInput(subjectId, mode, plannedFocusSeconds);
        String cleanMode = StudyRules.normalizeMode(mode);
        String cleanGoal = StudyRules.normalizeGoal(goal);
        StudySettings effectiveSettings = settings == null ? StudySettings.defaults() : settings;

        SQLiteDatabase db = helper.getWritableDatabase();
        long newId;
        db.beginTransaction();
        try {
            try (Cursor activeCursor = db.rawQuery(
                    "SELECT id FROM study_sessions WHERE status IN ('running','paused') LIMIT 1",
                    null)) {
                if (activeCursor.moveToFirst()) {
                    throw new IllegalStateException("Đang có phiên học chưa kết thúc.");
                }
            }

            long now = Math.max(0L, System.currentTimeMillis());
            long resolvedSubjectId;
            if (subjectId == StudyRules.SUBJECT_GENERAL_UNSPECIFIED) {
                resolvedSubjectId = resolveOrCreateGeneralSubject(db, now);
            } else {
                try (Cursor subjectCursor = db.rawQuery(
                        "SELECT id FROM subjects WHERE id = ? AND is_archived = 0",
                        new String[]{String.valueOf(subjectId)})) {
                    if (!subjectCursor.moveToFirst()) {
                        throw new IllegalArgumentException(
                                "Môn học đã lưu trữ hoặc không còn tồn tại. Vui lòng chọn lại môn.");
                    }
                }
                resolvedSubjectId = subjectId;
            }

            ContentValues values = new ContentValues();
            values.put("subject_id", resolvedSubjectId);
            values.putNull("device_id");
            if (cleanGoal == null) {
                values.putNull("goal");
            } else {
                values.put("goal", cleanGoal);
            }
            values.put("mode", cleanMode);
            values.putNull("scheduled_at_ms");
            values.put("started_at_ms", now);
            values.putNull("ended_at_ms");
            values.put("planned_focus_seconds", plannedFocusSeconds);
            values.put("focus_seconds", 0);
            values.put("tracked_seconds", 0);
            values.put("correct_seconds", 0);
            values.put("focus_block_seconds", Math.max(1, effectiveSettings.getFocusBlockSeconds()));
            values.put("short_break_seconds", Math.max(1, effectiveSettings.getShortBreakSeconds()));
            values.put("long_break_seconds", Math.max(1, effectiveSettings.getLongBreakSeconds()));
            values.put("cycles_before_long_break",
                    Math.max(1, effectiveSettings.getCyclesBeforeLongBreak()));
            values.put("status", StudySession.STATUS_RUNNING);
            values.put("created_at_ms", now);
            values.put("updated_at_ms", now);

            newId = db.insertOrThrow("study_sessions", null, values);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return getById(newId);
    }

    public StudySession checkpointProgress(long sessionId, int focusSeconds) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            SessionMeta meta = readSessionMeta(db, sessionId);
            if (!StudySession.STATUS_RUNNING.equals(meta.status)
                    && !StudySession.STATUS_PAUSED.equals(meta.status)) {
                return getById(sessionId);
            }
            int safeFocus = Math.max(meta.trackedSeconds, Math.max(meta.focusSeconds, focusSeconds));
            StudyRules.validatePostureBounds(
                    meta.deviceId, safeFocus, meta.trackedSeconds, meta.correctSeconds);

            long now = Math.max(meta.createdAtMs, System.currentTimeMillis());
            ContentValues values = new ContentValues();
            values.put("focus_seconds", safeFocus);
            values.put("updated_at_ms", now);
            db.update("study_sessions", values, "id = ?", new String[]{String.valueOf(sessionId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return getById(sessionId);
    }

    public StudySession pauseSession(long sessionId, int focusSeconds) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            SessionMeta meta = readSessionMeta(db, sessionId);
            if (!StudySession.STATUS_RUNNING.equals(meta.status)
                    && !StudySession.STATUS_PAUSED.equals(meta.status)) {
                throw new IllegalStateException("Phiên học không ở trạng thái đang chạy.");
            }
            int safeFocus = Math.max(meta.trackedSeconds, Math.max(meta.focusSeconds, focusSeconds));
            StudyRules.validatePostureBounds(
                    meta.deviceId, safeFocus, meta.trackedSeconds, meta.correctSeconds);

            long now = Math.max(meta.createdAtMs, System.currentTimeMillis());
            ContentValues values = new ContentValues();
            values.put("focus_seconds", safeFocus);
            values.put("status", StudySession.STATUS_PAUSED);
            values.put("updated_at_ms", now);
            db.update("study_sessions", values, "id = ?", new String[]{String.valueOf(sessionId)});

            closeOpenPostureEvents(db, sessionId, "paused", now);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return getById(sessionId);
    }

    public StudySession resumeSession(long sessionId) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            SessionMeta meta = readSessionMeta(db, sessionId);
            if (!StudySession.STATUS_PAUSED.equals(meta.status)
                    && !StudySession.STATUS_RUNNING.equals(meta.status)) {
                throw new IllegalStateException("Không thể tiếp tục phiên học đã kết thúc.");
            }
            long now = Math.max(meta.createdAtMs, System.currentTimeMillis());
            ContentValues values = new ContentValues();
            values.put("status", StudySession.STATUS_RUNNING);
            values.put("updated_at_ms", now);
            db.update("study_sessions", values, "id = ?", new String[]{String.valueOf(sessionId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return getById(sessionId);
    }

    public StudySession finishSession(long sessionId, int focusSeconds, String terminalStatus) {
        if (!StudySession.STATUS_COMPLETED.equals(terminalStatus)
                && !StudySession.STATUS_CANCELLED.equals(terminalStatus)
                && !StudySession.STATUS_INTERRUPTED.equals(terminalStatus)) {
            throw new IllegalArgumentException("Trạng thái kết thúc phiên học không hợp lệ.");
        }

        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            SessionMeta meta = readSessionMeta(db, sessionId);
            int safeFocus = Math.max(meta.trackedSeconds, Math.max(meta.focusSeconds, focusSeconds));
            if (meta.startedAtMs == null) {
                safeFocus = 0;
            }
            StudyRules.validatePostureBounds(
                    meta.deviceId, safeFocus, meta.trackedSeconds, meta.correctSeconds);

            long rawNow = System.currentTimeMillis();
            long minEnd = meta.startedAtMs == null
                    ? meta.createdAtMs
                    : Math.max(meta.createdAtMs, meta.startedAtMs);
            long now = Math.max(minEnd, rawNow);

            ContentValues values = new ContentValues();
            values.put("focus_seconds", safeFocus);
            values.put("status", terminalStatus);
            values.put("ended_at_ms", now);
            values.put("updated_at_ms", now);
            db.update("study_sessions", values, "id = ?", new String[]{String.valueOf(sessionId)});

            String endReason = StudySession.STATUS_INTERRUPTED.equals(terminalStatus)
                    ? "interrupted"
                    : "session_ended";
            closeOpenPostureEvents(db, sessionId, endReason, now);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return getById(sessionId);
    }

    private static long resolveOrCreateGeneralSubject(SQLiteDatabase db, long nowMs) {
        try (Cursor existing = db.rawQuery(
                "SELECT id FROM subjects WHERE lower(trim(name)) = lower(?) AND is_archived = 0 "
                        + "ORDER BY id ASC LIMIT 1",
                new String[]{DEFAULT_GENERAL_SUBJECT_NAME})) {
            if (existing.moveToFirst()) {
                return existing.getLong(0);
            }
        }
        ContentValues values = new ContentValues();
        values.putNull("semester_id");
        values.put("name", DEFAULT_GENERAL_SUBJECT_NAME);
        values.putNull("teacher_name");
        values.put("color_hex", "#6C7EE1");
        values.put("is_archived", 0);
        values.put("created_at_ms", nowMs);
        values.put("updated_at_ms", nowMs);
        return db.insertOrThrow("subjects", null, values);
    }

    private static void closeOpenPostureEvents(
            SQLiteDatabase db, long sessionId, String endReason, long nowMs) {
        db.execSQL(
                "UPDATE posture_events "
                        + "SET ended_at_ms = MAX(started_at_ms, ?), "
                        + "    end_reason = ?, "
                        + "    updated_at_ms = MAX(created_at_ms, ?) "
                        + "WHERE session_id = ? AND ended_at_ms IS NULL",
                new Object[]{nowMs, endReason, nowMs, sessionId});
    }

    private static SessionMeta readSessionMeta(SQLiteDatabase db, long sessionId) {
        String sql = "SELECT status, device_id, started_at_ms, focus_seconds, "
                + "tracked_seconds, correct_seconds, created_at_ms "
                + "FROM study_sessions WHERE id = ?";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(sessionId)})) {
            if (!cursor.moveToFirst()) {
                throw new IllegalArgumentException("Phiên học không còn tồn tại.");
            }
            return new SessionMeta(
                    cursor.getString(0),
                    cursor.isNull(1) ? null : cursor.getLong(1),
                    cursor.isNull(2) ? null : cursor.getLong(2),
                    cursor.getInt(3),
                    cursor.getInt(4),
                    cursor.getInt(5),
                    cursor.getLong(6));
        }
    }

    private static StudySession readRow(Cursor cursor) {
        int deviceIdx = cursor.getColumnIndexOrThrow("device_id");
        int goalIdx = cursor.getColumnIndexOrThrow("goal");
        int schedIdx = cursor.getColumnIndexOrThrow("scheduled_at_ms");
        int startIdx = cursor.getColumnIndexOrThrow("started_at_ms");
        int endIdx = cursor.getColumnIndexOrThrow("ended_at_ms");

        return new StudySession(
                cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                cursor.getLong(cursor.getColumnIndexOrThrow("subject_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("subject_name")),
                cursor.getString(cursor.getColumnIndexOrThrow("subject_color_hex")),
                cursor.getInt(cursor.getColumnIndexOrThrow("subject_archived")) == 1,
                cursor.isNull(deviceIdx) ? null : cursor.getLong(deviceIdx),
                cursor.isNull(goalIdx) ? null : cursor.getString(goalIdx),
                cursor.getString(cursor.getColumnIndexOrThrow("mode")),
                cursor.isNull(schedIdx) ? null : cursor.getLong(schedIdx),
                cursor.isNull(startIdx) ? null : cursor.getLong(startIdx),
                cursor.isNull(endIdx) ? null : cursor.getLong(endIdx),
                cursor.getInt(cursor.getColumnIndexOrThrow("planned_focus_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("focus_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("tracked_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("correct_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("focus_block_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("short_break_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("long_break_seconds")),
                cursor.getInt(cursor.getColumnIndexOrThrow("cycles_before_long_break")),
                cursor.getString(cursor.getColumnIndexOrThrow("status")),
                cursor.getLong(cursor.getColumnIndexOrThrow("created_at_ms")),
                cursor.getLong(cursor.getColumnIndexOrThrow("updated_at_ms"))
        );
    }

    private static final class SessionMeta {
        final String status;
        final Long deviceId;
        final Long startedAtMs;
        final int focusSeconds;
        final int trackedSeconds;
        final int correctSeconds;
        final long createdAtMs;

        SessionMeta(
                String status,
                Long deviceId,
                Long startedAtMs,
                int focusSeconds,
                int trackedSeconds,
                int correctSeconds,
                long createdAtMs) {
            this.status = status;
            this.deviceId = deviceId;
            this.startedAtMs = startedAtMs;
            this.focusSeconds = focusSeconds;
            this.trackedSeconds = trackedSeconds;
            this.correctSeconds = correctSeconds;
            this.createdAtMs = createdAtMs;
        }
    }
}
