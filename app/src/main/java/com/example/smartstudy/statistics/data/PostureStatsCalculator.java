package com.example.smartstudy.statistics.data;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pure-Java posture statistics aggregator for Today, This Week, Last Week, and Last 30 Days. */
public final class PostureStatsCalculator {
    public enum Period {
        THIS_WEEK,
        LAST_WEEK,
        TODAY,
        LAST_30_DAYS
    }

    public static final class DateRange {
        public final LocalDate start;
        public final LocalDate end;

        public DateRange(LocalDate start, LocalDate end) {
            this.start = start;
            this.end = end;
        }
    }

    public static final class BarBucket {
        public final String label;
        public final long trackedSeconds;
        public final long goodSeconds;
        public final boolean highlighted;

        public BarBucket(String label, long trackedSeconds, long goodSeconds, boolean highlighted) {
            this.label = label;
            this.trackedSeconds = trackedSeconds;
            this.goodSeconds = goodSeconds;
            this.highlighted = highlighted;
        }

        /** Returns 0..100 when trackedSeconds > 0, or -1 if no data for this bucket. */
        public int percent() {
            if (trackedSeconds <= 0L) return -1;
            return Math.max(0, Math.min(100, Math.round(100f * goodSeconds / (float) trackedSeconds)));
        }
    }

    public static final class Summary {
        public final Period period;
        public final long trackedSeconds;
        public final long goodSeconds;
        public final long badSeconds;
        public final long forwardSeconds;
        public final long leftSeconds;
        public final long rightSeconds;
        public final int alertCount;
        public final List<BarBucket> bars;
        public final List<PostureSessionRecord> sessions;

        public Summary(Period period, long trackedSeconds, long goodSeconds, long badSeconds,
                       long forwardSeconds, long leftSeconds, long rightSeconds,
                       int alertCount, List<BarBucket> bars, List<PostureSessionRecord> sessions) {
            this.period = period;
            this.trackedSeconds = trackedSeconds;
            this.goodSeconds = goodSeconds;
            this.badSeconds = badSeconds;
            this.forwardSeconds = forwardSeconds;
            this.leftSeconds = leftSeconds;
            this.rightSeconds = rightSeconds;
            this.alertCount = alertCount;
            this.bars = Collections.unmodifiableList(bars);
            this.sessions = Collections.unmodifiableList(sessions);
        }

        public int stablePercent() {
            if (trackedSeconds <= 0L) return -1;
            return Math.max(0, Math.min(100, Math.round(100f * goodSeconds / (float) trackedSeconds)));
        }

        public boolean hasData() {
            return trackedSeconds > 0L;
        }
    }

    private static final String[] WEEKDAY_LABELS = {"T2", "T3", "T4", "T5", "T6", "T7", "CN"};

    private PostureStatsCalculator() { }

    // Tính khoảng ngày [start..end] tương ứng với kỳ lọc (Hôm nay, Tuần này, Tuần trước, 30 ngày qua).
    public static DateRange rangeFor(Period period, LocalDate today) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        switch (period) {
            case TODAY:
                return new DateRange(today, today);
            case LAST_WEEK:
                LocalDate prevMonday = monday.minusWeeks(1);
                return new DateRange(prevMonday, prevMonday.plusDays(6));
            case LAST_30_DAYS:
                return new DateRange(today.minusDays(27), today); // 4 clean 7-day weeks
            case THIS_WEEK:
            default:
                return new DateRange(monday, monday.plusDays(6));
        }
    }

    // Cộng dồn thời gian tốt/xấu, số lần nhắc và tạo dữ liệu cột biểu đồ từ danh sách phiên trong kỳ lọc.
    public static Summary summarize(
            Period period,
            LocalDate today,
            ZoneId zone,
            List<PostureSessionRecord> records) {
        DateRange range = rangeFor(period, today);
        long tracked = 0L;
        long good = 0L;
        long bad = 0L;
        long forward = 0L;
        long left = 0L;
        long right = 0L;
        int alerts = 0;

        List<PostureSessionRecord> inRange = new ArrayList<>();
        if (records != null) {
            for (PostureSessionRecord record : records) {
                if (record == null || record.trackedSeconds <= 0L || record.dayKey == null) continue;
                LocalDate day;
                try {
                    day = LocalDate.parse(record.dayKey);
                } catch (RuntimeException ignored) {
                    continue;
                }
                if (day.isBefore(range.start) || day.isAfter(range.end)) continue;
                inRange.add(record);
                tracked += record.trackedSeconds;
                good += record.goodSeconds;
                bad += record.badSeconds;
                forward += record.forwardSeconds;
                left += record.leftSeconds;
                right += record.rightSeconds;
                alerts += record.alertCount;
            }
        }

        List<BarBucket> bars = buildBars(period, today, zone, range, inRange);
        return new Summary(period, tracked, good, bad, forward, left, right, alerts, bars, inRange);
    }

    // Gom các phiên đo vào từng cột biểu đồ (T2..CN cho tuần, Sáng..Tối cho hôm nay, Tuần 1..4 cho 30 ngày).
    private static List<BarBucket> buildBars(
            Period period,
            LocalDate today,
            ZoneId zone,
            DateRange range,
            List<PostureSessionRecord> inRange) {
        List<BarBucket> bars = new ArrayList<>();
        if (period == Period.THIS_WEEK || period == Period.LAST_WEEK) {
            Map<String, long[]> byDay = new HashMap<>();
            for (PostureSessionRecord r : inRange) {
                long[] pair = byDay.computeIfAbsent(r.dayKey, ignored -> new long[2]);
                pair[0] += r.trackedSeconds;
                pair[1] += r.goodSeconds;
            }
            for (int i = 0; i < 7; i++) {
                LocalDate day = range.start.plusDays(i);
                long[] pair = byDay.get(day.toString());
                long t = pair == null ? 0L : pair[0];
                long g = pair == null ? 0L : pair[1];
                bars.add(new BarBucket(WEEKDAY_LABELS[i], t, g, day.equals(today)));
            }
        } else if (period == Period.TODAY) {
            // 4 time-of-day blocks: Sáng (0-11), Trưa (11-14), Chiều (14-18), Tối (18-24)
            String[] labels = {"Sáng", "Trưa", "Chiều", "Tối"};
            long[] trackedSlot = new long[4];
            long[] goodSlot = new long[4];
            for (PostureSessionRecord r : inRange) {
                int hour = Instant.ofEpochMilli(r.startedAtMs).atZone(zone).getHour();
                int slot = hour < 11 ? 0 : hour < 14 ? 1 : hour < 18 ? 2 : 3;
                trackedSlot[slot] += r.trackedSeconds;
                goodSlot[slot] += r.goodSeconds;
            }
            int currentHour = Instant.now().atZone(zone).getHour();
            int currentSlot = currentHour < 11 ? 0 : currentHour < 14 ? 1 : currentHour < 18 ? 2 : 3;
            for (int i = 0; i < 4; i++) {
                bars.add(new BarBucket(labels[i], trackedSlot[i], goodSlot[i], i == currentSlot));
            }
        } else {
            // 4 rolling 7-day weeks ending today
            long[] trackedWeek = new long[4];
            long[] goodWeek = new long[4];
            for (PostureSessionRecord r : inRange) {
                LocalDate day = LocalDate.parse(r.dayKey);
                long daysFromStart = day.toEpochDay() - range.start.toEpochDay();
                int bucket = (int) Math.max(0, Math.min(3, daysFromStart / 7L));
                trackedWeek[bucket] += r.trackedSeconds;
                goodWeek[bucket] += r.goodSeconds;
            }
            String[] labels = {"Tuần 1", "Tuần 2", "Tuần 3", "Tuần 4"};
            for (int i = 0; i < 4; i++) {
                bars.add(new BarBucket(labels[i], trackedWeek[i], goodWeek[i], i == 3));
            }
        }
        return bars;
    }

    // Đổi số giây thành chuỗi thời lượng tiếng Việt tự nhiên (VD: "8 giờ 20 phút", "45 phút", "30 giây").
    public static String formatHumanDuration(long totalSeconds) {
        if (totalSeconds <= 0L) return "0 phút";
        if (totalSeconds < 60L) return totalSeconds + " giây";
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        if (hours > 0L && minutes > 0L) return hours + " giờ " + minutes + " phút";
        if (hours > 0L) return hours + " giờ";
        return minutes + " phút";
    }
}
