package com.example.smartstudy.core.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.io.File;
import java.time.Instant;
import java.time.ZoneId;

public class DatabaseHelper extends SQLiteOpenHelper {
    private static final String TAG = "DatabaseHelper";
    public static final String DATABASE_NAME = "smart_study.db";
    public static final int DATABASE_VERSION = 2;
    static final String LEGACY_POSTURE_DB_NAME = "smartstudy_posture_stats.db";
    private static DatabaseHelper instance;

    private final Context appContext;
    private boolean legacyPostureChecked;

    public static synchronized DatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new DatabaseHelper(context.getApplicationContext());
        }
        return instance;
    }

    public DatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
        this.appContext = context == null ? null : context.getApplicationContext();
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);

        // Bật kiểm tra khóa ngoại.
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // Tạo bảng, index và view theo thứ tự.
        for (String sql : DatabaseSchema.CREATE_STATEMENTS) {
            db.execSQL(sql);
        }

        // Tạo hồ sơ và cấu hình mặc định.
        long now = System.currentTimeMillis();
        insertDefaultRow(db, "user_profile", now);
        insertDefaultRow(db, "app_settings", now);
    }

    private void insertDefaultRow(
            SQLiteDatabase db, String table, long now) {

        ContentValues values = new ContentValues();
        values.put("id", 1);
        values.put("created_at_ms", now);
        values.put("updated_at_ms", now);

        db.insertOrThrow(table, null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        int version = oldVersion;
        if (version == 1) {
            for (String sql : DatabaseSchema.MIGRATE_V1_TO_V2_STATEMENTS) {
                db.execSQL(sql);
            }
            version = 2;
        }
        if (version != newVersion) {
            // Viết migration giữ dữ liệu trước khi tăng version.
            throw new SQLiteException(
                    "Missing migration from " + oldVersion + " to " + newVersion);
        }
    }

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        migrateLegacyPostureDbIfNeeded(db);
    }

    private synchronized void migrateLegacyPostureDbIfNeeded(SQLiteDatabase db) {
        if (legacyPostureChecked || appContext == null || db == null || db.isReadOnly()) {
            return;
        }
        File primaryFile = appContext.getDatabasePath(DATABASE_NAME);
        if (primaryFile == null || !primaryFile.getAbsolutePath().equals(db.getPath())) {
            return;
        }
        legacyPostureChecked = true;
        File legacyFile = appContext.getDatabasePath(LEGACY_POSTURE_DB_NAME);
        if (legacyFile == null || !legacyFile.exists()) {
            return;
        }
        if (importLegacyPostureDb(db, legacyFile)) {
            appContext.deleteDatabase(LEGACY_POSTURE_DB_NAME);
        }
    }

    /** Chép dữ liệu cũ từ smartstudy_posture_stats.db (nếu có) sang bảng posture_sessions chung. */
    public static boolean importLegacyPostureDb(SQLiteDatabase targetDb, File legacyFile) {
        if (targetDb == null || legacyFile == null || !legacyFile.exists()) {
            return false;
        }
        SQLiteDatabase legacyDb = null;
        try {
            legacyDb = SQLiteDatabase.openDatabase(
                    legacyFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
            try (Cursor tableCheck = legacyDb.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='posture_sessions'",
                    null)) {
                if (!tableCheck.moveToFirst()) {
                    return true;
                }
            }
            targetDb.beginTransaction();
            try {
                try (Cursor cursor = legacyDb.query(
                        "posture_sessions",
                        null,
                        null,
                        null,
                        null,
                        null,
                        "id ASC")) {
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
                        long started = Math.max(0L, cursor.getLong(startIdx));
                        long ended = Math.max(started, cursor.getLong(endIdx));
                        long tracked = Math.max(0L, cursor.getLong(trackedIdx));
                        if (tracked <= 0L) {
                            continue;
                        }
                        String dayKey = cursor.getString(dayIdx);
                        if (dayKey == null || !dayKey.matches("\\d{4}-\\d{2}-\\d{2}")) {
                            dayKey = Instant.ofEpochMilli(started)
                                    .atZone(ZoneId.systemDefault())
                                    .toLocalDate()
                                    .toString();
                        }
                        if (postureSessionExists(targetDb, dayKey, started, ended, tracked)) {
                            continue;
                        }
                        String deviceName = cursor.getString(deviceIdx);
                        if (deviceName == null || deviceName.trim().isEmpty()) {
                            deviceName = "SmartStudy-BLE";
                        } else {
                            deviceName = deviceName.trim();
                        }

                        ContentValues values = new ContentValues();
                        values.put("day_key", dayKey);
                        values.put("started_at_ms", started);
                        values.put("ended_at_ms", ended);
                        values.put("tracked_seconds", tracked);
                        values.put("good_seconds", Math.min(tracked, Math.max(0L, cursor.getLong(goodIdx))));
                        values.put("bad_seconds", Math.min(tracked, Math.max(0L, cursor.getLong(badIdx))));
                        values.put("forward_seconds", Math.max(0L, cursor.getLong(forwardIdx)));
                        values.put("left_seconds", Math.max(0L, cursor.getLong(leftIdx)));
                        values.put("right_seconds", Math.max(0L, cursor.getLong(rightIdx)));
                        values.put("alert_count", Math.max(0, cursor.getInt(alertIdx)));
                        values.put("device_name", deviceName);
                        targetDb.insertOrThrow("posture_sessions", null, values);
                    }
                }
                targetDb.setTransactionSuccessful();
                return true;
            } finally {
                targetDb.endTransaction();
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Không thể chuyển dữ liệu từ DB tư thế cũ", e);
            return false;
        } finally {
            if (legacyDb != null) {
                legacyDb.close();
            }
        }
    }

    private static boolean postureSessionExists(
            SQLiteDatabase db,
            String dayKey,
            long startedAtMs,
            long endedAtMs,
            long trackedSeconds) {
        try (Cursor exists = db.rawQuery(
                "SELECT 1 FROM posture_sessions "
                        + "WHERE day_key = ? AND started_at_ms = ? AND ended_at_ms = ? AND tracked_seconds = ? "
                        + "LIMIT 1",
                new String[]{
                        dayKey,
                        String.valueOf(startedAtMs),
                        String.valueOf(endedAtMs),
                        String.valueOf(trackedSeconds)
                })) {
            return exists.moveToFirst();
        }
    }
}

