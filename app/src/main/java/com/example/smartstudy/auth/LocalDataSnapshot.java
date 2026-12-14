package com.example.smartstudy.auth;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.statistics.data.PostureHistoryDAO;
import com.example.smartstudy.statistics.data.PostureSessionRecord;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.List;

/**
 * Serializes and restores all local SmartStudy user data (smart_study.db + posture stats)
 * as a single compact JSON snapshot, respecting every SQLite foreign key and CHECK constraint.
 */
public final class LocalDataSnapshot {
    public static final class ExportResult {
        public final String payloadJson;
        public final String contentHash;
        public final int subjectCount;
        public final int scheduleCount;
        public final int examCount;
        public final int studySessionCount;
        public final int postureSessionCount;

        ExportResult(String payloadJson, String contentHash, int subjectCount, int scheduleCount,
                     int examCount, int studySessionCount, int postureSessionCount) {
            this.payloadJson = payloadJson;
            this.contentHash = contentHash;
            this.subjectCount = subjectCount;
            this.scheduleCount = scheduleCount;
            this.examCount = examCount;
            this.studySessionCount = studySessionCount;
            this.postureSessionCount = postureSessionCount;
        }
    }

    // Order strictly satisfies foreign-key dependencies on restore (parents before children).
    private static final String[] STUDY_TABLES_INSERT_ORDER = {
            "semesters",
            "subjects",
            "schedules",
            "schedule_exceptions",
            "assignments",
            "exams",
            "devices",
            "study_sessions",
            "posture_events"
    };

    // Reverse dependency order for safe clearing (children before parents).
    private static final String[] STUDY_TABLES_DELETE_ORDER = {
            "posture_events",
            "study_sessions",
            "devices",
            "schedule_exceptions",
            "schedules",
            "assignments",
            "exams",
            "subjects",
            "semesters"
    };

    private LocalDataSnapshot() { }

    // Xuất toàn bộ các bảng SQLite + posture_sessions + profile_meta thành chuỗi JSON kèm mã băm SHA-256.
    public static ExportResult exportAll(Context context) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schemaVersion", 2);

        SQLiteDatabase studyDb = DatabaseHelper.getInstance(context).getReadableDatabase();
        root.put("user_profile", readTable(studyDb, "user_profile"));
        root.put("app_settings", readTable(studyDb, "app_settings"));

        int subjectCount = 0;
        int scheduleCount = 0;
        int examCount = 0;
        int studySessionCount = 0;
        for (String table : STUDY_TABLES_INSERT_ORDER) {
            JSONArray rows = readTable(studyDb, table);
            root.put(table, rows);
            if ("subjects".equals(table)) subjectCount = rows.length();
            else if ("schedules".equals(table)) scheduleCount = rows.length();
            else if ("exams".equals(table)) examCount = rows.length();
            else if ("study_sessions".equals(table)) studySessionCount = rows.length();
        }

        PostureHistoryDAO postureDao = new PostureHistoryDAO(context);
        List<PostureSessionRecord> postureRecords = postureDao.getSessionsBetween("1970-01-01", "2999-12-31");
        JSONArray postureArray = new JSONArray();
        for (PostureSessionRecord r : postureRecords) {
            JSONObject obj = new JSONObject();
            obj.put("day_key", r.dayKey);
            obj.put("started_at_ms", r.startedAtMs);
            obj.put("ended_at_ms", r.endedAtMs);
            obj.put("tracked_seconds", r.trackedSeconds);
            obj.put("good_seconds", r.goodSeconds);
            obj.put("bad_seconds", r.badSeconds);
            obj.put("forward_seconds", r.forwardSeconds);
            obj.put("left_seconds", r.leftSeconds);
            obj.put("right_seconds", r.rightSeconds);
            obj.put("alert_count", r.alertCount);
            obj.put("device_name", r.deviceName);
            postureArray.put(obj);
        }
        root.put("posture_sessions", postureArray);
        root.put("profile_meta", ProfileMetadataStore.toJson(context));
        // Compute deterministic fingerprint BEFORE adding exportedAtMs so identical data has identical hash.
        String contentHash = sha256Hex(root.toString());
        root.put("exportedAtMs", System.currentTimeMillis());
        return new ExportResult(
                root.toString(),
                contentHash,
                subjectCount,
                scheduleCount,
                examCount,
                studySessionCount,
                postureArray.length());
    }

    // Tính mã băm SHA-256 dạng chuỗi hex để phát hiện dữ liệu có thay đổi hay không trước khi đồng bộ.
    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception ignored) {
            return String.valueOf(input == null ? 0 : input.hashCode());
        }
    }

    // Khôi phục toàn bộ dữ liệu từ chuỗi JSON Cloud vào SQLite (trong 1 Transaction đúng thứ tự khóa ngoại) và hồ sơ.
    public static void restoreAll(Context context, String payloadJson) throws JSONException {
        if (payloadJson == null || payloadJson.trim().isEmpty()) return;
        JSONObject root = new JSONObject(payloadJson);

        SQLiteDatabase studyDb = DatabaseHelper.getInstance(context).getWritableDatabase();
        studyDb.beginTransaction();
        try {
            for (String table : STUDY_TABLES_DELETE_ORDER) {
                studyDb.delete(table, null, null);
            }
            updateSingletonRow(studyDb, "user_profile", root.optJSONArray("user_profile"));
            updateSingletonRow(studyDb, "app_settings", root.optJSONArray("app_settings"));
            for (String table : STUDY_TABLES_INSERT_ORDER) {
                JSONArray rows = root.optJSONArray(table);
                if (rows == null) continue;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null) continue;
                    studyDb.insertOrThrow(table, null, toContentValues(row));
                }
            }
            studyDb.setTransactionSuccessful();
        } finally {
            studyDb.endTransaction();
        }

        PostureHistoryDAO postureDao = new PostureHistoryDAO(context);
        postureDao.clearAll();
        JSONArray postureRows = root.optJSONArray("posture_sessions");
        if (postureRows != null) {
            for (int i = 0; i < postureRows.length(); i++) {
                JSONObject row = postureRows.optJSONObject(i);
                if (row == null) continue;
                postureDao.upsertSession(
                        -1L,
                        row.optLong("started_at_ms", 0L),
                        row.optLong("ended_at_ms", 0L),
                        row.optLong("tracked_seconds", 0L),
                        row.optLong("good_seconds", 0L),
                        row.optLong("bad_seconds", 0L),
                        row.optLong("forward_seconds", 0L),
                        row.optLong("left_seconds", 0L),
                        row.optLong("right_seconds", 0L),
                        row.optInt("alert_count", 0),
                        row.optString("device_name", "SmartStudy-BLE"));
            }
        }
        ProfileMetadataStore.fromJson(context, root.optJSONObject("profile_meta"));
    }

    // Xóa sạch toàn bộ dữ liệu học tập, tư thế và hồ sơ cục bộ trên máy khi đăng xuất hoặc đổi tài khoản.
    public static void clearAllUserData(Context context) {
        SQLiteDatabase studyDb = DatabaseHelper.getInstance(context).getWritableDatabase();
        studyDb.beginTransaction();
        try {
            for (String table : STUDY_TABLES_DELETE_ORDER) {
                studyDb.delete(table, null, null);
            }
            ContentValues profile = new ContentValues();
            profile.put("display_name", "Bạn");
            profile.put("updated_at_ms", System.currentTimeMillis());
            studyDb.update("user_profile", profile, "id = 1", null);
            studyDb.setTransactionSuccessful();
        } finally {
            studyDb.endTransaction();
        }
        new PostureHistoryDAO(context).clearAll();
        ProfileMetadataStore.clearAll(context);
    }

    // Đọc động toàn bộ các dòng và mọi cột của một bảng SQLite chuyển thành JSONArray.
    private static JSONArray readTable(SQLiteDatabase db, String table) throws JSONException {
        JSONArray array = new JSONArray();
        try (Cursor cursor = db.query(table, null, null, null, null, null, null)) {
            int colCount = cursor.getColumnCount();
            while (cursor.moveToNext()) {
                JSONObject row = new JSONObject();
                for (int i = 0; i < colCount; i++) {
                    String name = cursor.getColumnName(i);
                    switch (cursor.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL:
                            row.put(name, JSONObject.NULL);
                            break;
                        case Cursor.FIELD_TYPE_INTEGER:
                            row.put(name, cursor.getLong(i));
                            break;
                        case Cursor.FIELD_TYPE_FLOAT:
                            row.put(name, cursor.getDouble(i));
                            break;
                        case Cursor.FIELD_TYPE_STRING:
                            row.put(name, cursor.getString(i));
                            break;
                        default:
                            row.put(name, JSONObject.NULL);
                            break;
                    }
                }
                array.put(row);
            }
        }
        return array;
    }

    // Cập nhật dòng duy nhất (id = 1) của bảng user_profile hoặc app_settings khi khôi phục.
    private static void updateSingletonRow(SQLiteDatabase db, String table, JSONArray rows) {
        if (rows == null || rows.length() == 0) return;
        JSONObject row = rows.optJSONObject(0);
        if (row == null) return;
        ContentValues values = toContentValues(row);
        values.remove("id");
        if (values.size() > 0) {
            db.update(table, values, "id = 1", null);
        }
    }

    // Chuyển một dòng JSONObject thành ContentValues đúng kiểu dữ liệu để chèn vào SQLite.
    private static ContentValues toContentValues(JSONObject row) {
        ContentValues values = new ContentValues();
        Iterator<String> keys = row.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (row.isNull(key)) {
                values.putNull(key);
            } else {
                Object val = row.opt(key);
                if (val instanceof Number) {
                    if (val instanceof Double || val instanceof Float) {
                        values.put(key, ((Number) val).doubleValue());
                    } else {
                        values.put(key, ((Number) val).longValue());
                    }
                } else if (val instanceof Boolean) {
                    values.put(key, ((Boolean) val) ? 1 : 0);
                } else if (val != null) {
                    values.put(key, val.toString());
                }
            }
        }
        return values;
    }
}
