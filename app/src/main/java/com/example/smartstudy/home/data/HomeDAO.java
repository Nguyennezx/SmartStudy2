package com.example.smartstudy.home.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.schedule.data.ScheduleCalendar;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** C6: Cursor, SQL có tham số, chỉ đọc database chung và chạy ngoài UI thread. */
public final class HomeDAO {
    private final DatabaseHelper helper;
    public HomeDAO(Context context) { this(DatabaseHelper.getInstance(context)); }
    HomeDAO(DatabaseHelper helper) { this.helper = helper; }
    public HomeSnapshot load(Instant now) {
        SQLiteDatabase db = helper.getReadableDatabase();
        db.beginTransactionNonExclusive();
        try {
            ScheduleDAO.CalendarData calendar = new ScheduleDAO(helper).getCalendarData();
            ZoneId zone = ZoneId.of(calendar.timeZoneId);
            LocalDate day = now.atZone(zone).toLocalDate();
            long dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli();
            long dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            List<HomeSnapshot.Task> tasks = readTasks(db, dayStart, dayEnd, -1);
            if (tasks.isEmpty()) {
                long horizon = day.plusDays(8).atStartOfDay(zone).toInstant().toEpochMilli();
                tasks = readTasks(db, dayEnd, horizon, 3);
            }
            long seconds;
            // Quy ước chung: focus_seconds đã ghi của phiên bắt đầu trong ngày.
            // Không tự tính thời gian đang chạy, không bỏ lịch sử môn lưu trữ.
            try (Cursor c = db.rawQuery("SELECT COALESCE(SUM(focus_seconds),0) FROM study_sessions "
                    + "WHERE started_at_ms>=? AND started_at_ms<?",
                    new String[]{String.valueOf(dayStart), String.valueOf(dayEnd)})) {
                c.moveToFirst(); seconds = c.getLong(0);
            }
            HomeSnapshot result = new HomeSnapshot(day, zone, ScheduleCalendar.onDate(
                    ScheduleCalendar.buildWeek(day, zone, calendar.schedules, calendar.exceptions), day),
                    tasks, calendar.exceptions, seconds,
                    TodayAgenda.exams(new ExamDAO(helper).getAll(), day, zone));
            db.setTransactionSuccessful();
            return result;
        } finally { db.endTransaction(); }
    }

    private List<HomeSnapshot.Task> readTasks(SQLiteDatabase db, long from, long to, int limit) {
        List<HomeSnapshot.Task> tasks = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT a.id,a.title,s.name,a.description,a.due_at_ms "
                + "FROM assignments a JOIN subjects s ON s.id=a.subject_id "
                + "WHERE a.status<>'done' AND s.is_archived=0 AND a.due_at_ms>=? AND a.due_at_ms<? "
                + "ORDER BY a.due_at_ms,a.id LIMIT ?",
                new String[]{String.valueOf(from), String.valueOf(to), String.valueOf(limit)})) {
            while (cursor.moveToNext()) {
                tasks.add(new HomeSnapshot.Task(cursor.getLong(0), cursor.getString(1),
                        cursor.getString(2), cursor.getString(3), cursor.getLong(4)));
            }
        }
        return tasks;
    }
}
