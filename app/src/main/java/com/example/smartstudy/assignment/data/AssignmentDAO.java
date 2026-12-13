package com.example.smartstudy.assignment.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.assignment.reminder.AssignmentReminderCoordinator;
import com.example.smartstudy.core.database.DatabaseHelper;

import java.util.ArrayList;
import java.util.List;

/** DAO thao tác SQLite cho bảng assignments qua DatabaseHelper dùng chung. */
public final class AssignmentDAO {
    public static final String DEFAULT_GENERAL_SUBJECT_NAME = "Tự học";

    public static final class StatusCounts {
        public final int todo;
        public final int inProgress;
        public final int done;
        public final int overdue;

        public StatusCounts(int todo, int inProgress, int done, int overdue) {
            this.todo = todo;
            this.inProgress = inProgress;
            this.done = done;
            this.overdue = overdue;
        }
    }

    private static final String BASE_SELECT =
            "SELECT a.*, s.name AS subject_name, s.color_hex AS subject_color_hex, "
                    + "s.is_archived AS subject_archived "
                    + "FROM assignments a "
                    + "JOIN subjects s ON s.id = a.subject_id ";

    private static final String DEFAULT_ORDER =
            "ORDER BY CASE WHEN a.status='done' THEN 1 ELSE 0 END, "
                    + "CASE WHEN a.due_at_ms IS NULL THEN 1 ELSE 0 END, "
                    + "a.due_at_ms ASC, "
                    + "CASE a.priority WHEN 'high' THEN 0 WHEN 'medium' THEN 1 ELSE 2 END, "
                    + "a.id DESC";

    private final DatabaseHelper helper;
    private final Context appContext;

    public AssignmentDAO(Context context) {
        this.helper = DatabaseHelper.getInstance(context);
        this.appContext = context.getApplicationContext();
    }

    public AssignmentDAO(DatabaseHelper helper) {
        this.helper = helper;
        this.appContext = null;
    }

    public List<Assignment> getAll() {
        List<Assignment> result = new ArrayList<>();
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                BASE_SELECT + DEFAULT_ORDER, null)) {
            while (cursor.moveToNext()) {
                result.add(readRow(cursor));
            }
        }
        return result;
    }

    public Assignment getById(long id) {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                BASE_SELECT + "WHERE a.id = ?",
                new String[]{String.valueOf(id)})) {
            if (cursor.moveToFirst()) {
                return readRow(cursor);
            }
        }
        return null;
    }

    public List<Assignment> getUpcomingIncomplete(long untilMs, int limit) {
        List<Assignment> result = new ArrayList<>();
        String sql = BASE_SELECT
                + "WHERE a.status <> 'done' AND s.is_archived = 0 "
                + "AND a.due_at_ms IS NOT NULL AND a.due_at_ms < ? "
                + "ORDER BY a.due_at_ms ASC, a.id ASC "
                + (limit > 0 ? "LIMIT ?" : "");
        String[] args = limit > 0
                ? new String[]{String.valueOf(untilMs), String.valueOf(limit)}
                : new String[]{String.valueOf(untilMs)};
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                result.add(readRow(cursor));
            }
        }
        return result;
    }

    public StatusCounts getStatusCounts(long nowMs) {
        String sql = "SELECT "
                + "COALESCE(SUM(CASE WHEN status='todo' THEN 1 ELSE 0 END), 0), "
                + "COALESCE(SUM(CASE WHEN status='in_progress' THEN 1 ELSE 0 END), 0), "
                + "COALESCE(SUM(CASE WHEN status='done' THEN 1 ELSE 0 END), 0), "
                + "COALESCE(SUM(CASE WHEN status<>'done' AND due_at_ms IS NOT NULL AND due_at_ms < ? THEN 1 ELSE 0 END), 0) "
                + "FROM assignments";
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                sql, new String[]{String.valueOf(nowMs)})) {
            if (cursor.moveToFirst()) {
                return new StatusCounts(
                        cursor.getInt(0),
                        cursor.getInt(1),
                        cursor.getInt(2),
                        cursor.getInt(3));
            }
        }
        return new StatusCounts(0, 0, 0, 0);
    }

    public boolean isRemindersEnabled() {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                "SELECT reminders_enabled FROM app_settings WHERE id = 1", null)) {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0) == 1;
            }
        }
        return true;
    }

    public String getTimeZoneId() {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                "SELECT time_zone_id FROM app_settings WHERE id = 1", null)) {
            if (cursor.moveToFirst()) {
                String zone = cursor.getString(0);
                if (zone != null && !zone.trim().isEmpty()) {
                    return zone.trim();
                }
            }
        }
        return "Asia/Ho_Chi_Minh";
    }

    public long insert(
            long subjectId,
            String title,
            String description,
            Long dueAtMs,
            String priority,
            String status,
            Integer remindBeforeMinutes) {
        AssignmentRules.validateForSave(subjectId, title, dueAtMs, priority, status, remindBeforeMinutes);
        String cleanTitle = AssignmentRules.normalizeTitle(title);
        String cleanDesc = AssignmentRules.normalizeDescription(description);
        String cleanPriority = AssignmentRules.normalizePriority(priority);
        String cleanStatus = AssignmentRules.normalizeStatus(status);
        Integer cleanRemind = AssignmentRules.resolveRemindBeforeMinutes(dueAtMs, remindBeforeMinutes);

        SQLiteDatabase db = helper.getWritableDatabase();
        long id;
        db.beginTransaction();
        try {
            long now = Math.max(0L, System.currentTimeMillis());
            long resolvedSubjectId;
            if (subjectId == AssignmentRules.SUBJECT_GENERAL_UNSPECIFIED) {
                resolvedSubjectId = resolveOrCreateGeneralSubject(db, now);
            } else {
                requireSubject(db, subjectId, true);
                resolvedSubjectId = subjectId;
            }
            Long completedAtMs = AssignmentRules.resolveCompletedAtMs(cleanStatus, null, now);

            ContentValues values = new ContentValues();
            values.put("subject_id", resolvedSubjectId);
            values.put("title", cleanTitle);
            putNullableString(values, "description", cleanDesc);
            putNullableLong(values, "due_at_ms", dueAtMs);
            values.put("priority", cleanPriority);
            values.put("status", cleanStatus);
            putNullableLong(values, "completed_at_ms", completedAtMs);
            putNullableInt(values, "remind_before_minutes", cleanRemind);
            values.put("created_at_ms", now);
            values.put("updated_at_ms", now);

            id = db.insertOrThrow("assignments", null, values);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        if (appContext != null) {
            AssignmentReminderCoordinator.refresh(appContext);
        }
        return id;
    }

    public void update(
            long id,
            long subjectId,
            String title,
            String description,
            Long dueAtMs,
            String priority,
            String status,
            Integer remindBeforeMinutes) {
        AssignmentRules.validateForSave(subjectId, title, dueAtMs, priority, status, remindBeforeMinutes);
        String cleanTitle = AssignmentRules.normalizeTitle(title);
        String cleanDesc = AssignmentRules.normalizeDescription(description);
        String cleanPriority = AssignmentRules.normalizePriority(priority);
        String cleanStatus = AssignmentRules.normalizeStatus(status);
        Integer cleanRemind = AssignmentRules.resolveRemindBeforeMinutes(dueAtMs, remindBeforeMinutes);

        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            long createdAtMs;
            long currentSubjectId;
            Long existingCompletedAtMs;
            try (Cursor cursor = db.rawQuery(
                    "SELECT created_at_ms, subject_id, completed_at_ms FROM assignments WHERE id = ?",
                    new String[]{String.valueOf(id)})) {
                if (!cursor.moveToFirst()) {
                    throw new IllegalArgumentException("Bài tập không còn tồn tại.");
                }
                createdAtMs = cursor.getLong(0);
                currentSubjectId = cursor.getLong(1);
                existingCompletedAtMs = cursor.isNull(2) ? null : cursor.getLong(2);
            }

            long now = Math.max(createdAtMs, System.currentTimeMillis());
            long resolvedSubjectId;
            if (subjectId == AssignmentRules.SUBJECT_GENERAL_UNSPECIFIED) {
                resolvedSubjectId = resolveOrCreateGeneralSubject(db, now);
            } else {
                boolean subjectChanged = subjectId != currentSubjectId;
                requireSubject(db, subjectId, subjectChanged);
                resolvedSubjectId = subjectId;
            }

            Long completedAtMs = AssignmentRules.resolveCompletedAtMs(
                    cleanStatus, existingCompletedAtMs, now);

            ContentValues values = new ContentValues();
            values.put("subject_id", resolvedSubjectId);
            values.put("title", cleanTitle);
            putNullableString(values, "description", cleanDesc);
            putNullableLong(values, "due_at_ms", dueAtMs);
            values.put("priority", cleanPriority);
            values.put("status", cleanStatus);
            putNullableLong(values, "completed_at_ms", completedAtMs);
            putNullableInt(values, "remind_before_minutes", cleanRemind);
            values.put("updated_at_ms", now);

            if (db.update("assignments", values, "id = ?", new String[]{String.valueOf(id)}) != 1) {
                throw new IllegalArgumentException("Bài tập không còn tồn tại.");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        if (appContext != null) {
            AssignmentReminderCoordinator.assignmentChanged(appContext, id);
        }
    }

    public void updateStatus(long id, String newStatus) {
        String cleanStatus = AssignmentRules.normalizeStatus(newStatus);
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            long createdAtMs;
            Long existingCompletedAtMs;
            try (Cursor cursor = db.rawQuery(
                    "SELECT created_at_ms, completed_at_ms FROM assignments WHERE id = ?",
                    new String[]{String.valueOf(id)})) {
                if (!cursor.moveToFirst()) {
                    throw new IllegalArgumentException("Bài tập không còn tồn tại.");
                }
                createdAtMs = cursor.getLong(0);
                existingCompletedAtMs = cursor.isNull(1) ? null : cursor.getLong(1);
            }

            long now = Math.max(createdAtMs, System.currentTimeMillis());
            Long completedAtMs = AssignmentRules.resolveCompletedAtMs(
                    cleanStatus, existingCompletedAtMs, now);

            ContentValues values = new ContentValues();
            values.put("status", cleanStatus);
            putNullableLong(values, "completed_at_ms", completedAtMs);
            values.put("updated_at_ms", now);

            if (db.update("assignments", values, "id = ?", new String[]{String.valueOf(id)}) != 1) {
                throw new IllegalArgumentException("Bài tập không còn tồn tại.");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        if (appContext != null) {
            AssignmentReminderCoordinator.assignmentChanged(appContext, id);
        }
    }

    public void delete(long id) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            if (db.delete("assignments", "id = ?", new String[]{String.valueOf(id)}) != 1) {
                throw new IllegalArgumentException("Bài tập không còn tồn tại.");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        if (appContext != null) {
            AssignmentReminderCoordinator.assignmentDeleted(appContext, id);
        }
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

    private void requireSubject(SQLiteDatabase db, long subjectId, boolean mustBeActive) {
        String sql = mustBeActive
                ? "SELECT id FROM subjects WHERE id = ? AND is_archived = 0"
                : "SELECT id FROM subjects WHERE id = ?";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(subjectId)})) {
            if (!cursor.moveToFirst()) {
                throw new IllegalArgumentException(mustBeActive
                        ? "Môn học đã lưu trữ hoặc không còn tồn tại. Vui lòng chọn lại môn."
                        : "Môn học không còn tồn tại.");
            }
        }
    }

    private static void putNullableString(ContentValues values, String key, String value) {
        if (value == null) {
            values.putNull(key);
        } else {
            values.put(key, value);
        }
    }

    private static void putNullableLong(ContentValues values, String key, Long value) {
        if (value == null) {
            values.putNull(key);
        } else {
            values.put(key, value);
        }
    }

    private static void putNullableInt(ContentValues values, String key, Integer value) {
        if (value == null) {
            values.putNull(key);
        } else {
            values.put(key, value);
        }
    }

    private static Assignment readRow(Cursor cursor) {
        int descIdx = cursor.getColumnIndexOrThrow("description");
        int dueIdx = cursor.getColumnIndexOrThrow("due_at_ms");
        int completedIdx = cursor.getColumnIndexOrThrow("completed_at_ms");
        int remindIdx = cursor.getColumnIndexOrThrow("remind_before_minutes");

        return new Assignment(
                cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                cursor.getLong(cursor.getColumnIndexOrThrow("subject_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("subject_name")),
                cursor.getString(cursor.getColumnIndexOrThrow("subject_color_hex")),
                cursor.getInt(cursor.getColumnIndexOrThrow("subject_archived")) == 1,
                cursor.getString(cursor.getColumnIndexOrThrow("title")),
                cursor.isNull(descIdx) ? null : cursor.getString(descIdx),
                cursor.isNull(dueIdx) ? null : cursor.getLong(dueIdx),
                cursor.getString(cursor.getColumnIndexOrThrow("priority")),
                cursor.getString(cursor.getColumnIndexOrThrow("status")),
                cursor.isNull(completedIdx) ? null : cursor.getLong(completedIdx),
                cursor.isNull(remindIdx) ? null : cursor.getInt(remindIdx),
                cursor.getLong(cursor.getColumnIndexOrThrow("created_at_ms")),
                cursor.getLong(cursor.getColumnIndexOrThrow("updated_at_ms"))
        );
    }
}
