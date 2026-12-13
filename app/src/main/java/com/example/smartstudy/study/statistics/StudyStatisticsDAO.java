package com.example.smartstudy.study.statistics;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.assignment.data.AssignmentRules;
import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.study.data.StudySettings;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** DAO tổng hợp thống kê bài tập, thời gian học và lịch sử phiên học từ smart_study.db. */
public final class StudyStatisticsDAO {
    private final DatabaseHelper helper;

    public StudyStatisticsDAO(Context context) {
        this.helper = DatabaseHelper.getInstance(context);
    }

    public StudyStatisticsDAO(DatabaseHelper helper) {
        this.helper = helper;
    }

    public StudyStatisticsSnapshot loadSnapshot(int rangeMode, long nowMs) {
        SQLiteDatabase db = helper.getReadableDatabase();
        db.beginTransactionNonExclusive();
        try {
            int dailyGoalMinutes = StudySettings.DEFAULT_DAILY_GOAL_MINUTES;
            ZoneId zone = ZoneId.of(StudySettings.DEFAULT_TIME_ZONE_ID);
            try (Cursor settingsCursor = db.rawQuery(
                    "SELECT daily_goal_minutes, time_zone_id FROM app_settings WHERE id = 1",
                    null)) {
                if (settingsCursor.moveToFirst()) {
                    dailyGoalMinutes = Math.max(1, settingsCursor.getInt(0));
                    zone = safeZone(settingsCursor.getString(1));
                }
            }

            LocalDate today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
            StudyStatisticsRules.RangeBounds bounds =
                    StudyStatisticsRules.computeRangeBounds(rangeMode, today, zone);
            boolean hasBounds = bounds.startMs != null && bounds.endMs != null;
            String[] rangeArgs = hasBounds
                    ? new String[]{String.valueOf(bounds.startMs), String.valueOf(bounds.endMs)}
                    : null;
            String rangeClause = hasBounds
                    ? " AND ss.started_at_ms >= ? AND ss.started_at_ms < ?"
                    : "";

            // 1. Thống kê bài tập (tổng thể, quá hạn, sắp đến hạn, ưu tiên và theo từng môn)
            int todoCount = 0;
            int inProgressCount = 0;
            int doneCount = 0;
            int overdueCount = 0;
            int upcomingCount = 0;
            int highOpenCount = 0;
            int mediumOpenCount = 0;
            int lowOpenCount = 0;
            long upcomingHorizonMs = nowMs + AssignmentRules.UPCOMING_WINDOW_MS;

            String assignmentSql = "SELECT "
                    + "COALESCE(SUM(CASE WHEN status='todo' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status='in_progress' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status='done' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status<>'done' AND due_at_ms IS NOT NULL AND due_at_ms < ? THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status<>'done' AND due_at_ms IS NOT NULL AND due_at_ms >= ? AND due_at_ms <= ? THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status<>'done' AND priority='high' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status<>'done' AND priority='medium' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN status<>'done' AND priority='low' THEN 1 ELSE 0 END), 0) "
                    + "FROM assignments";
            try (Cursor c = db.rawQuery(assignmentSql, new String[]{
                    String.valueOf(nowMs),
                    String.valueOf(nowMs),
                    String.valueOf(upcomingHorizonMs)
            })) {
                if (c.moveToFirst()) {
                    todoCount = c.getInt(0);
                    inProgressCount = c.getInt(1);
                    doneCount = c.getInt(2);
                    overdueCount = c.getInt(3);
                    upcomingCount = c.getInt(4);
                    highOpenCount = c.getInt(5);
                    mediumOpenCount = c.getInt(6);
                    lowOpenCount = c.getInt(7);
                }
            }

            List<StudyStatisticsSnapshot.AssignmentSubjectStat> assignmentBySubject = new ArrayList<>();
            String assignmentSubjectSql = "SELECT a.subject_id, sub.name, sub.color_hex, sub.is_archived, "
                    + "COUNT(*) AS total_count, "
                    + "COALESCE(SUM(CASE WHEN a.status='done' THEN 1 ELSE 0 END), 0) AS done_count, "
                    + "COALESCE(SUM(CASE WHEN a.status<>'done' AND a.due_at_ms IS NOT NULL AND a.due_at_ms < ? THEN 1 ELSE 0 END), 0) AS overdue_count "
                    + "FROM assignments a "
                    + "JOIN subjects sub ON sub.id = a.subject_id "
                    + "GROUP BY a.subject_id, sub.name, sub.color_hex, sub.is_archived "
                    + "ORDER BY (COUNT(*) - COALESCE(SUM(CASE WHEN a.status='done' THEN 1 ELSE 0 END), 0)) DESC, "
                    + "COUNT(*) DESC, sub.name COLLATE NOCASE ASC";
            try (Cursor c = db.rawQuery(assignmentSubjectSql, new String[]{String.valueOf(nowMs)})) {
                while (c.moveToNext()) {
                    assignmentBySubject.add(new StudyStatisticsSnapshot.AssignmentSubjectStat(
                            c.getLong(0),
                            c.getString(1),
                            c.getString(2),
                            c.getInt(3) == 1,
                            c.getInt(4),
                            c.getInt(5),
                            c.getInt(6)));
                }
            }

            // 2. Thống kê phiên học & thời gian học
            long totalFocusSeconds = 0L;
            int totalSessions = 0;
            int completedSessions = 0;
            int cancelledSessions = 0;
            int interruptedSessions = 0;
            String summarySql = "SELECT "
                    + "COALESCE(SUM(ss.focus_seconds), 0), "
                    + "COUNT(*), "
                    + "COALESCE(SUM(CASE WHEN ss.status='completed' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN ss.status='cancelled' THEN 1 ELSE 0 END), 0), "
                    + "COALESCE(SUM(CASE WHEN ss.status='interrupted' THEN 1 ELSE 0 END), 0) "
                    + "FROM study_sessions ss "
                    + "WHERE ss.started_at_ms IS NOT NULL" + rangeClause;
            try (Cursor c = db.rawQuery(summarySql, rangeArgs)) {
                if (c.moveToFirst()) {
                    totalFocusSeconds = c.getLong(0);
                    totalSessions = c.getInt(1);
                    completedSessions = c.getInt(2);
                    cancelledSessions = c.getInt(3);
                    interruptedSessions = c.getInt(4);
                }
            }

            long todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
            long todayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            long todayFocusSeconds = 0L;
            try (Cursor c = db.rawQuery(
                    "SELECT COALESCE(SUM(focus_seconds), 0) FROM study_sessions "
                            + "WHERE started_at_ms >= ? AND started_at_ms < ?",
                    new String[]{String.valueOf(todayStart), String.valueOf(todayEnd)})) {
                if (c.moveToFirst()) {
                    todayFocusSeconds = c.getLong(0);
                }
            }

            // 3. Biểu đồ 7 ngày gần nhất
            long sevenDayStart = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli();
            Map<LocalDate, Long> focusByDate = new HashMap<>();
            try (Cursor c = db.rawQuery(
                    "SELECT started_at_ms, focus_seconds FROM study_sessions "
                            + "WHERE started_at_ms >= ? AND started_at_ms < ?",
                    new String[]{String.valueOf(sevenDayStart), String.valueOf(todayEnd)})) {
                while (c.moveToNext()) {
                    long startedMs = c.getLong(0);
                    long focusSec = Math.max(0L, c.getLong(1));
                    LocalDate d = Instant.ofEpochMilli(startedMs).atZone(zone).toLocalDate();
                    focusByDate.put(d, focusByDate.getOrDefault(d, 0L) + focusSec);
                }
            }
            List<StudyStatisticsRules.DailyPoint> sevenDaySeries =
                    StudyStatisticsRules.buildSevenDaySeries(today, focusByDate);

            // 4. Phân bổ thời gian học theo môn
            List<StudyStatisticsSnapshot.StudySubjectStat> studyBySubject = new ArrayList<>();
            String studySubjectSql = "SELECT ss.subject_id, sub.name, sub.color_hex, sub.is_archived, "
                    + "COALESCE(SUM(ss.focus_seconds), 0) AS total_focus, COUNT(*) AS session_count "
                    + "FROM study_sessions ss "
                    + "JOIN subjects sub ON sub.id = ss.subject_id "
                    + "WHERE ss.started_at_ms IS NOT NULL" + rangeClause + " "
                    + "GROUP BY ss.subject_id, sub.name, sub.color_hex, sub.is_archived "
                    + "ORDER BY total_focus DESC, sub.name COLLATE NOCASE ASC";
            try (Cursor c = db.rawQuery(studySubjectSql, rangeArgs)) {
                while (c.moveToNext()) {
                    studyBySubject.add(new StudyStatisticsSnapshot.StudySubjectStat(
                            c.getLong(0),
                            c.getString(1),
                            c.getString(2),
                            c.getInt(3) == 1,
                            c.getLong(4),
                            c.getInt(5)));
                }
            }

            // 5. Lịch sử phiên học
            List<StudyStatisticsSnapshot.SessionHistoryItem> historyItems = new ArrayList<>();
            String historySql = "SELECT ss.id, ss.subject_id, sub.name, sub.color_hex, "
                    + "sub.is_archived, ss.mode, ss.goal, ss.status, ss.started_at_ms, "
                    + "ss.ended_at_ms, ss.focus_seconds "
                    + "FROM study_sessions ss "
                    + "JOIN subjects sub ON sub.id = ss.subject_id "
                    + "WHERE ss.started_at_ms IS NOT NULL" + rangeClause + " "
                    + "ORDER BY ss.started_at_ms DESC, ss.id DESC";
            try (Cursor c = db.rawQuery(historySql, rangeArgs)) {
                while (c.moveToNext()) {
                    historyItems.add(new StudyStatisticsSnapshot.SessionHistoryItem(
                            c.getLong(0),
                            c.getLong(1),
                            c.getString(2),
                            c.getString(3),
                            c.getInt(4) == 1,
                            c.getString(5),
                            c.isNull(6) ? null : c.getString(6),
                            c.getString(7),
                            c.isNull(8) ? null : c.getLong(8),
                            c.isNull(9) ? null : c.getLong(9),
                            c.getInt(10)));
                }
            }

            long dailyGoalSeconds = (long) dailyGoalMinutes * 60L;
            long rangeGoalSeconds = rangeMode == StudyStatisticsRules.RANGE_TODAY
                    ? dailyGoalSeconds
                    : (rangeMode == StudyStatisticsRules.RANGE_WEEK ? dailyGoalSeconds * 7L : dailyGoalSeconds);

            db.setTransactionSuccessful();
            return new StudyStatisticsSnapshot(
                    rangeMode,
                    zone,
                    dailyGoalMinutes,
                    rangeGoalSeconds,
                    todoCount,
                    inProgressCount,
                    doneCount,
                    overdueCount,
                    upcomingCount,
                    highOpenCount,
                    mediumOpenCount,
                    lowOpenCount,
                    assignmentBySubject,
                    totalFocusSeconds,
                    todayFocusSeconds,
                    totalSessions,
                    completedSessions,
                    cancelledSessions,
                    interruptedSessions,
                    sevenDaySeries,
                    studyBySubject,
                    historyItems);
        } finally {
            db.endTransaction();
        }
    }

    private static ZoneId safeZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (Exception ignored) {
            return ZoneId.of(StudySettings.DEFAULT_TIME_ZONE_ID);
        }
    }
}
