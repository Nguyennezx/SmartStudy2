package com.example.smartstudy.study.statistics;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class StudyStatisticsRulesTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    public void computeRangeBounds_matchesTodayWeekAndAll() {
        LocalDate today = LocalDate.of(2026, 12, 13);

        StudyStatisticsRules.RangeBounds todayBounds = StudyStatisticsRules.computeRangeBounds(
                StudyStatisticsRules.RANGE_TODAY, today, ZONE);
        assertNotNull(todayBounds.startMs);
        assertNotNull(todayBounds.endMs);
        assertEquals(24L * 60 * 60 * 1000, todayBounds.endMs - todayBounds.startMs);

        StudyStatisticsRules.RangeBounds weekBounds = StudyStatisticsRules.computeRangeBounds(
                StudyStatisticsRules.RANGE_WEEK, today, ZONE);
        assertNotNull(weekBounds.startMs);
        assertNotNull(weekBounds.endMs);
        assertEquals(7L * 24 * 60 * 60 * 1000, weekBounds.endMs - weekBounds.startMs);

        StudyStatisticsRules.RangeBounds allBounds = StudyStatisticsRules.computeRangeBounds(
                StudyStatisticsRules.RANGE_ALL, today, ZONE);
        assertNull(allBounds.startMs);
        assertNull(allBounds.endMs);
    }

    @Test
    public void percent_handlesZeroAndCapsAtHundred() {
        assertEquals(0, StudyStatisticsRules.percent(5, 0));
        assertEquals(0, StudyStatisticsRules.percent(-1, 10));
        assertEquals(50, StudyStatisticsRules.percent(1, 2));
        assertEquals(100, StudyStatisticsRules.percent(15, 10));
    }

    @Test
    public void buildSevenDaySeries_fillsMissingDaysAndOrdersChronologically() {
        LocalDate today = LocalDate.of(2026, 12, 13); // Chủ nhật
        Map<LocalDate, Long> map = new HashMap<>();
        map.put(today.minusDays(6), 1500L);
        map.put(today, 3000L);

        List<StudyStatisticsRules.DailyPoint> series =
                StudyStatisticsRules.buildSevenDaySeries(today, map);
        assertEquals(7, series.size());
        assertEquals(today.minusDays(6), series.get(0).date);
        assertEquals("T2", series.get(0).shortLabel);
        assertEquals(1500L, series.get(0).focusSeconds);

        assertEquals(0L, series.get(3).focusSeconds);

        assertEquals(today, series.get(6).date);
        assertEquals("CN", series.get(6).shortLabel);
        assertEquals(3000L, series.get(6).focusSeconds);
    }

    @Test
    public void formatShortDurationForBar_formatsSecondsMinutesAndHours() {
        assertEquals("", StudyStatisticsRules.formatShortDurationForBar(0L));
        assertEquals("<1p", StudyStatisticsRules.formatShortDurationForBar(30L));
        assertEquals("25p", StudyStatisticsRules.formatShortDurationForBar(1500L));
        assertEquals("1g", StudyStatisticsRules.formatShortDurationForBar(3600L));
        assertEquals("1g30", StudyStatisticsRules.formatShortDurationForBar(5400L));
    }

    @Test
    public void computeGoalReferenceScale_keepsChartReadableAgainstDailyGoal() {
        assertEquals(0L, StudyStatisticsRules.computeGoalReferenceScale(0L, 7200L));
        assertEquals(900L, StudyStatisticsRules.computeGoalReferenceScale(900L, 7200L));
        assertEquals(7200L, StudyStatisticsRules.computeGoalReferenceScale(5400L, 7200L));
        assertEquals(9000L, StudyStatisticsRules.computeGoalReferenceScale(9000L, 7200L));
    }
}
