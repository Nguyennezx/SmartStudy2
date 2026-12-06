package com.example.smartstudy.home.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.smartstudy.core.database.DatabaseHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@RunWith(AndroidJUnit4.class)
public class HomeDAOTest {
    private final ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
    private final LocalDate day = LocalDate.of(2026, 12, 7);
    private SQLiteDatabase db;
    private HomeDAO dao;

    @Before public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = SQLiteDatabase.create(null);
        DatabaseHelper helper = new DatabaseHelper(context) {
            @Override public SQLiteDatabase getReadableDatabase() { return db; }
            @Override public SQLiteDatabase getWritableDatabase() { return db; }
        };
        helper.onConfigure(db);
        helper.onCreate(db);
        db.execSQL("UPDATE app_settings SET time_zone_id=? WHERE id=1", new String[]{zone.getId()});
        db.execSQL("INSERT INTO subjects(id,name,is_archived,created_at_ms,updated_at_ms) "
                + "VALUES (1,'Java',0,1,1),(2,'SQL',1,1,1)");
        dao = new HomeDAO(helper);
    }

    @After public void close() {
        if (db != null) db.close();
    }

    @Test public void todayIncludesAllUnfinishedTasksEvenIfTheHourHasPassed() {
        task(1, "Từ hôm qua", at(-1), "todo");
        task(1, "Ngày mai", at(1440), "todo");
        task(1, "Tối nay", at(1439), "todo");
        task(1, "Buổi trưa", at(720), "in_progress");
        task(1, "Sáng nay", at(0), "todo");
        task(1, "Chiều nay", at(900), "todo");
        task(1, "Đã nộp", at(390), "done");
        task(2, "Môn lưu trữ", at(500), "todo");

        assertEquals(Arrays.asList("Sáng nay", "Buổi trưa", "Chiều nay", "Tối nay"), titles());
    }

    @Test public void fallbackShowsAtMostThreeTasksThroughTheSeventhDay() {
        task(1, "Không có hạn", null, "todo");
        task(1, "Từ hôm qua", at(-1), "in_progress");
        task(1, "Đã nộp hôm nay", at(500), "done");
        task(1, "Ngày thứ tám", at(8 * 1440), "todo");
        assertTrue(titles().isEmpty());

        task(1, "Cuối ngày thứ bảy", at(8 * 1440 - 1), "todo");
        assertEquals(Arrays.asList("Cuối ngày thứ bảy"), titles());

        task(1, "Ngày thứ hai", at(2 * 1440), "todo");
        task(1, "Ngày mai", at(1440), "todo");
        task(1, "Ngày thứ ba", at(3 * 1440), "todo");
        assertEquals(Arrays.asList("Ngày mai", "Ngày thứ hai", "Ngày thứ ba"), titles());
    }

    private Instant at(long minute) {
        return day.atStartOfDay(zone).plusMinutes(minute).toInstant();
    }

    private void task(long subject, String name, Instant due, String status) {
        db.execSQL("INSERT INTO assignments(subject_id,title,due_at_ms,status,completed_at_ms,"
                        + "created_at_ms,updated_at_ms) VALUES (?,?,?,?,?,1,1)",
                new Object[]{subject, name, due == null ? null : due.toEpochMilli(),
                        status, "done".equals(status) ? 1L : null});
    }

    private List<String> titles() {
        return dao.load(at(750)).tasks.stream().map(task -> task.title).collect(Collectors.toList());
    }
}
