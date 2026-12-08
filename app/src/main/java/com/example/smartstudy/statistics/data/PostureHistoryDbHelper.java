package com.example.smartstudy.statistics.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** Dedicated SQLite database for standalone SmartStudy-BLE posture statistics. */
final class PostureHistoryDbHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "smartstudy_posture_stats.db";
    private static final int DB_VERSION = 1;
    static final String TABLE_SESSIONS = "posture_sessions";

    private static PostureHistoryDbHelper instance;

    static synchronized PostureHistoryDbHelper getInstance(Context context) {
        if (instance == null) {
            instance = new PostureHistoryDbHelper(context.getApplicationContext());
        }
        return instance;
    }

    private PostureHistoryDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_SESSIONS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "day_key TEXT NOT NULL,"
                + "started_at_ms INTEGER NOT NULL,"
                + "ended_at_ms INTEGER NOT NULL,"
                + "tracked_seconds INTEGER NOT NULL DEFAULT 0,"
                + "good_seconds INTEGER NOT NULL DEFAULT 0,"
                + "bad_seconds INTEGER NOT NULL DEFAULT 0,"
                + "forward_seconds INTEGER NOT NULL DEFAULT 0,"
                + "left_seconds INTEGER NOT NULL DEFAULT 0,"
                + "right_seconds INTEGER NOT NULL DEFAULT 0,"
                + "alert_count INTEGER NOT NULL DEFAULT 0,"
                + "device_name TEXT NOT NULL DEFAULT 'SmartStudy-BLE'"
                + ");");
        db.execSQL("CREATE INDEX idx_posture_sessions_day ON "
                + TABLE_SESSIONS + "(day_key, started_at_ms DESC);");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1 initial schema
    }
}
