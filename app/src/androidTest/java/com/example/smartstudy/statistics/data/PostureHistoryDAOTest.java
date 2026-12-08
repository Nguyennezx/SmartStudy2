package com.example.smartstudy.statistics.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.smartstudy.core.database.DatabaseHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** Kiểm tra PostureHistoryDAO dùng chung DatabaseHelper, migration v1->v2 và chuyển dữ liệu cũ. */
@RunWith(AndroidJUnit4.class)
public class PostureHistoryDAOTest {
    private Context context;
    private File dbFile;
    private File legacyFile;
    private SQLiteDatabase db;
    private DatabaseHelper helper;
    private PostureHistoryDAO dao;

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        dbFile = File.createTempFile("posture-shared-test-", ".db", context.getCacheDir());
        db = SQLiteDatabase.openOrCreateDatabase(dbFile, null);
        helper = new DatabaseHelper(context) {
            @Override
            public SQLiteDatabase getWritableDatabase() {
                return db;
            }

            @Override
            public SQLiteDatabase getReadableDatabase() {
                return db;
            }
        };
        helper.onConfigure(db);
        helper.onCreate(db);
        dao = new PostureHistoryDAO(helper);
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        if (dbFile != null) SQLiteDatabase.deleteDatabase(dbFile);
        if (legacyFile != null) SQLiteDatabase.deleteDatabase(legacyFile);
    }

    @Test
    public void upsertQueryUpdateAndClearWorkOnSharedDatabaseHelper() {
        long startMs = LocalDate.of(2026, 12, 8)
                .atTime(9, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
        long endMs = startMs + 600_000L;

        long id = dao.upsertSession(-1L, startMs, endMs, 600, 500, 100, 60, 20, 20, 2, "SmartStudy-BLE");
        assertTrue(id > 0L);

        long updatedId = dao.upsertSession(id, startMs, endMs + 120_000L, 720, 600, 120, 70, 25, 25, 3, "SmartStudy-BLE");
        assertEquals(id, updatedId);

        List<PostureSessionRecord> rows = dao.getSessionsBetween("2026-12-01", "2026-12-31");
        assertEquals(1, rows.size());
        assertEquals("2026-12-08", rows.get(0).dayKey);
        assertEquals(720L, rows.get(0).trackedSeconds);
        assertEquals(600L, rows.get(0).goodSeconds);
        assertEquals(3, rows.get(0).alertCount);

        dao.clearAll();
        assertTrue(dao.getSessionsBetween("2026-12-01", "2026-12-31").isEmpty());
    }

    @Test
    public void upgradeFromV1CreatesPostureSessionsAndKeepsExistingTables() {
        db.execSQL("DROP TABLE posture_sessions");
        db.execSQL("INSERT INTO subjects(id, name, created_at_ms, updated_at_ms) VALUES(1, 'Toan', 1, 1)");

        helper.onUpgrade(db, 1, 2);

        long startMs = LocalDate.of(2026, 12, 8)
                .atTime(10, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
        long id = dao.upsertSession(-1L, startMs, startMs + 300_000L, 300, 270, 30, 30, 0, 0, 1, "SmartStudy-BLE");
        assertTrue(id > 0L);

        try (Cursor c = db.rawQuery("SELECT name FROM subjects WHERE id = 1", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("Toan", c.getString(0));
        }
        assertEquals(1, dao.getSessionsBetween("2026-12-08", "2026-12-08").size());
    }

    @Test
    public void importLegacyPostureDbCopiesRowsIdempotently() throws Exception {
        legacyFile = File.createTempFile("legacy-posture-test-", ".db", context.getCacheDir());
        SQLiteDatabase legacyDb = SQLiteDatabase.openOrCreateDatabase(legacyFile, null);
        try {
            legacyDb.execSQL("CREATE TABLE posture_sessions ("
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
            legacyDb.execSQL("INSERT INTO posture_sessions "
                    + "(day_key, started_at_ms, ended_at_ms, tracked_seconds, good_seconds, bad_seconds, "
                    + "forward_seconds, left_seconds, right_seconds, alert_count, device_name) "
                    + "VALUES ('2026-12-07', 1796600000000, 1796600900000, 900, 810, 90, 50, 20, 20, 2, 'SmartStudy-BLE')");
        } finally {
            legacyDb.close();
        }

        assertTrue(DatabaseHelper.importLegacyPostureDb(db, legacyFile));
        assertTrue(DatabaseHelper.importLegacyPostureDb(db, legacyFile));

        List<PostureSessionRecord> rows = dao.getSessionsBetween("2026-12-01", "2026-12-31");
        assertEquals(1, rows.size());
        assertEquals("2026-12-07", rows.get(0).dayKey);
        assertEquals(900L, rows.get(0).trackedSeconds);
        assertEquals(810L, rows.get(0).goodSeconds);
    }
}
