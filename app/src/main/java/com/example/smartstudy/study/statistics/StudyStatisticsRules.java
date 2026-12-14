package com.example.smartstudy.study.statistics;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Quy tắc thuần Java cho thống kê bài tập và phiên học theo ngày/tuần/tổng thể. */
public final class StudyStatisticsRules {
    public static final int RANGE_TODAY = 0;
    public static final int RANGE_WEEK = 1;
    public static final int RANGE_ALL = 2;

    public static final class RangeBounds {
        public final Long startMs;
        public final Long endMs;

        public RangeBounds(Long startMs, Long endMs) {
            this.startMs = startMs;
            this.endMs = endMs;
        }
    }

    public static final class DailyPoint {
        public final LocalDate date;
        public final String shortLabel;
        public final long focusSeconds;

        public DailyPoint(LocalDate date, String shortLabel, long focusSeconds) {
            this.date = date;
            this.shortLabel = shortLabel;
            this.focusSeconds = focusSeconds;
        }
    }

    private StudyStatisticsRules() {
    }

    public static RangeBounds computeRangeBounds(int rangeMode, LocalDate today, ZoneId zone) {
        if (rangeMode == RANGE_TODAY) {
            long start = today.atStartOfDay(zone).toInstant().toEpochMilli();
            long end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            return new RangeBounds(start, end);
        }
        if (rangeMode == RANGE_WEEK) {
            long start = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli();
            long end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            return new RangeBounds(start, end);
        }
        return new RangeBounds(null, null);
    }

    public static int percent(long numerator, long denominator) {
        if (numerator <= 0L || denominator <= 0L) {
            return 0;
        }
        return (int) Math.min(100L, Math.round(numerator * 100.0 / denominator));
    }

    public static List<DailyPoint> buildSevenDaySeries(LocalDate today, Map<LocalDate, Long> focusByDate) {
        List<DailyPoint> points = new ArrayList<>(7);
        for (int offset = 6; offset >= 0; offset--) {
            LocalDate day = today.minusDays(offset);
            long seconds = focusByDate != null && focusByDate.containsKey(day)
                    ? Math.max(0L, focusByDate.get(day))
                    : 0L;
            points.add(new DailyPoint(day, shortDayLabel(day.getDayOfWeek()), seconds));
        }
        return Collections.unmodifiableList(points);
    }

    public static String formatShortDurationForBar(long focusSeconds) {
        if (focusSeconds <= 0L) {
            return "";
        }
        if (focusSeconds < 60L) {
            return "<1p";
        }
        if (focusSeconds < 3600L) {
            return (focusSeconds / 60L) + "p";
        }
        long hours = focusSeconds / 3600L;
        long mins = (focusSeconds % 3600L) / 60L;
        return mins == 0L ? (hours + "g") : (hours + "g" + mins);
    }

    public static long computeGoalReferenceScale(long maxDaySeconds, long dailyGoalSeconds) {
        if (maxDaySeconds <= 0L) {
            return 0L;
        }
        if (dailyGoalSeconds > 0L && dailyGoalSeconds <= maxDaySeconds * 2L) {
            return Math.max(maxDaySeconds, dailyGoalSeconds);
        }
        return maxDaySeconds;
    }

    private static String shortDayLabel(DayOfWeek dayOfWeek) {
        switch (dayOfWeek) {
            case MONDAY:
                return "T2";
            case TUESDAY:
                return "T3";
            case WEDNESDAY:
                return "T4";
            case THURSDAY:
                return "T5";
            case FRIDAY:
                return "T6";
            case SATURDAY:
                return "T7";
            case SUNDAY:
            default:
                return "CN";
        }
    }
}
