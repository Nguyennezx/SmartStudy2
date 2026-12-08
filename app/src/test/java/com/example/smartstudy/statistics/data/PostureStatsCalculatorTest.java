package com.example.smartstudy.statistics.data;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class PostureStatsCalculatorTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static PostureSessionRecord record(
            long id, String dayKey, int hour, long trackedSec, long goodSec,
            long fwdSec, long leftSec, long rightSec, int alerts) {
        long startMs = LocalDate.parse(dayKey).atTime(hour, 15).atZone(ZONE).toInstant().toEpochMilli();
        return new PostureSessionRecord(
                id, dayKey, startMs, startMs + trackedSec * 1000L,
                trackedSec, goodSec, trackedSec - goodSec,
                fwdSec, leftSec, rightSec, alerts, "SmartStudy-BLE");
    }

    @Test public void summarizesThisWeekAcrossMondayToSundayWithEmptyDaysUnscored() {
        // 2026-12-09 is Wednesday (T4). Week is Mon 2026-12-07 (T2) .. Sun 2026-12-13 (CN).
        LocalDate today = LocalDate.of(2026, 12, 9);
        List<PostureSessionRecord> records = Arrays.asList(
                record(1, "2026-12-07", 9, 1000, 800, 150, 30, 20, 3),  // T2: 80%
                record(2, "2026-12-09", 14, 2000, 1800, 100, 60, 40, 2), // T4: 90%
                record(3, "2026-12-06", 10, 3000, 1000, 1500, 250, 250, 9) // Last week (excluded)
        );

        PostureStatsCalculator.Summary summary = PostureStatsCalculator.summarize(
                PostureStatsCalculator.Period.THIS_WEEK, today, ZONE, records);

        assertTrue(summary.hasData());
        assertEquals(3000L, summary.trackedSeconds);
        assertEquals(2600L, summary.goodSeconds);
        assertEquals(400L, summary.badSeconds);
        assertEquals(250L, summary.forwardSeconds);
        assertEquals(90L, summary.leftSeconds);
        assertEquals(60L, summary.rightSeconds);
        assertEquals(5, summary.alertCount);
        assertEquals(87, summary.stablePercent()); // 2600 / 3000 = 86.67% -> 87%
        assertEquals(2, summary.sessions.size());

        assertEquals(7, summary.bars.size());
        assertEquals("T2", summary.bars.get(0).label);
        assertEquals(80, summary.bars.get(0).percent());
        assertEquals("T3", summary.bars.get(1).label);
        assertEquals(-1, summary.bars.get(1).percent()); // No data != 0%
        assertEquals("T4", summary.bars.get(2).label);
        assertEquals(90, summary.bars.get(2).percent());
        assertTrue(summary.bars.get(2).highlighted);
        assertEquals("CN", summary.bars.get(6).label);
        assertEquals(-1, summary.bars.get(6).percent());
    }

    @Test public void emptyPeriodReportsNoDataAndFormatsHumanDurations() {
        LocalDate today = LocalDate.of(2026, 12, 9);
        PostureStatsCalculator.Summary empty = PostureStatsCalculator.summarize(
                PostureStatsCalculator.Period.THIS_WEEK, today, ZONE, Collections.emptyList());

        assertFalse(empty.hasData());
        assertEquals(-1, empty.stablePercent());
        assertEquals(0, empty.alertCount);
        assertEquals(7, empty.bars.size());

        assertEquals("0 phút", PostureStatsCalculator.formatHumanDuration(0L));
        assertEquals("45 giây", PostureStatsCalculator.formatHumanDuration(45L));
        assertEquals("45 phút", PostureStatsCalculator.formatHumanDuration(45 * 60L));
        assertEquals("2 giờ", PostureStatsCalculator.formatHumanDuration(2 * 3600L));
        assertEquals("8 giờ 20 phút", PostureStatsCalculator.formatHumanDuration(8 * 3600L + 20 * 60L));
    }

    @Test public void todayPeriodGroupsIntoFourDayparts() {
        LocalDate today = LocalDate.of(2026, 12, 9);
        List<PostureSessionRecord> records = Arrays.asList(
                record(1, "2026-12-09", 8, 600, 540, 60, 0, 0, 1),   // Sáng: 90%
                record(2, "2026-12-09", 20, 600, 360, 240, 0, 0, 3)  // Tối: 60%
        );

        PostureStatsCalculator.Summary summary = PostureStatsCalculator.summarize(
                PostureStatsCalculator.Period.TODAY, today, ZONE, records);

        assertEquals(4, summary.bars.size());
        assertEquals("Sáng", summary.bars.get(0).label);
        assertEquals(90, summary.bars.get(0).percent());
        assertEquals("Trưa", summary.bars.get(1).label);
        assertEquals(-1, summary.bars.get(1).percent());
        assertEquals("Tối", summary.bars.get(3).label);
        assertEquals(60, summary.bars.get(3).percent());
        assertEquals(75, summary.stablePercent());
    }
}
