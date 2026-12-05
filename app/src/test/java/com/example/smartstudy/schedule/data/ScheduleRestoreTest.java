package com.example.smartstudy.schedule.data;

import org.junit.Test;
import java.time.Instant;
import java.time.LocalDate;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class ScheduleRestoreTest {
    @Test
    public void movingAClassIgnoresOnlyItsOriginalOccurrence() {
        LocalDate original = LocalDate.parse("2026-10-19");
        LocalDate following = original.plusWeeks(1);
        Schedule source = new Schedule(1, 1, 1, 510, 630, original.toString(), following.toString(),
                "Asia/Ho_Chi_Minh", null, null, null);
        List<Schedule> schedules = Collections.singletonList(source);
        assertNull(ScheduleRules.findOccurrenceConflict(source, original, original, 510, 630,
                schedules, Collections.emptyMap()));
        assertNotNull(ScheduleRules.findOccurrenceConflict(source, original, following, 510, 630,
                schedules, Collections.emptyMap()));
        Map<Long, List<ScheduleException>> moved = Collections.singletonMap(1L, Collections.singletonList(
                new ScheduleException(1, following.toString(), original.toString(), 510, 630)));
        assertNotNull(ScheduleRules.findOccurrenceConflict(source, original, original, 510, 630,
                schedules, moved));
    }

    private Schedule lesson(long id, int day, int start, int end, String date, String zone) {
        Schedule schedule = new Schedule(id, id, day, start, end, date, date, zone, "", "", null);
        schedule.setSubjectDisplay("Môn " + id, "#6C7EE1");
        return schedule;
    }

    private Schedule monday(long id, int start, int end) {
        return lesson(id, 1, start, end, "2026-10-19", "Asia/Ho_Chi_Minh");
    }

    @Test
    public void overlappingRestoredLessonIsBlockedButAdjacentIsAllowed() {
        Schedule restoring = monday(1, 510, 630);
        Schedule active = monday(2, 600, 660);
        ScheduleRules.Conflict conflict = ScheduleRules.findRestoreConflict(restoring,
                Arrays.asList(restoring, active), Collections.emptyMap());
        assertNotNull(conflict);
        assertEquals(2, conflict.schedule.getId());
        assertEquals("2026-10-19", conflict.date.toString());
        assertNull(ScheduleRules.findRestoreConflict(restoring,
                Arrays.asList(restoring, monday(2, 630, 690)), Collections.emptyMap()));
    }

    @Test
    public void cancelledRestoredOccurrenceDoesNotBlockRestore() {
        Schedule restoring = monday(1, 510, 630);
        Map<Long, List<ScheduleException>> exceptions = Collections.singletonMap(1L,
                Collections.singletonList(new ScheduleException(1, "2026-10-19", null, null, null)));
        assertNull(ScheduleRules.findRestoreConflict(restoring,
                Arrays.asList(monday(2, 510, 630)), exceptions));
    }

    @Test
    public void movedRestoredOccurrenceChecksItsActualDateOutsideOriginalRange() {
        Schedule restoring = monday(1, 510, 630);
        Map<Long, List<ScheduleException>> exceptions = Collections.singletonMap(1L,
                Collections.singletonList(new ScheduleException(1, "2026-10-19", "2026-10-20", 600, 660)));
        assertNull(ScheduleRules.findRestoreConflict(restoring,
                Arrays.asList(monday(2, 510, 630)), exceptions));
        Schedule active = lesson(2, 2, 600, 660, "2026-10-20", "Asia/Ho_Chi_Minh");
        assertNotNull(ScheduleRules.findRestoreConflict(restoring, Arrays.asList(active), exceptions));
    }

    @Test
    public void activeLessonCancellationIsAlsoRespected() {
        Schedule restoring = monday(1, 510, 630);
        Map<Long, List<ScheduleException>> exceptions = Collections.singletonMap(2L,
                Collections.singletonList(new ScheduleException(2, "2026-10-19", null, null, null)));
        assertNull(ScheduleRules.findRestoreConflict(restoring,
                Arrays.asList(monday(2, 510, 630)), exceptions));
    }

    @Test
    public void restoresCompareAbsoluteTimeAcrossDifferentLocalDates() {
        Schedule restoring = lesson(1, 1, 30, 90, "2026-10-19", "Asia/Ho_Chi_Minh");
        Schedule active = lesson(2, 7, 1050, 1110, "2026-10-18", "UTC");
        assertNotNull(ScheduleRules.findRestoreConflict(restoring,
                Arrays.asList(active), Collections.emptyMap()));
    }

    @Test
    public void invalidMovedOriginalDoesNotInventARestoredOccurrence() {
        Schedule restoring = monday(1, 510, 630);
        Map<Long, List<ScheduleException>> exceptions = Collections.singletonMap(1L,
                Collections.singletonList(new ScheduleException(1, "2026-10-12", "2026-10-20", 600, 660)));
        Schedule active = lesson(2, 2, 600, 660, "2026-10-20", "Asia/Ho_Chi_Minh");
        assertNull(ScheduleRules.findRestoreConflict(restoring, Arrays.asList(active), exceptions));
    }

    @Test
    public void examAcrossMidnightOverlapsMovedLessonButNotCancelledOrAdjacentLesson() {
        Schedule schedule = lesson(1, 1, 30, 90, "2026-10-19", "Asia/Ho_Chi_Minh");
        Instant examStart = Instant.parse("2026-10-18T16:45:00Z");
        Instant examEnd = Instant.parse("2026-10-18T17:45:00Z");
        assertNotNull(ScheduleRules.findOverlappingOccurrence(
                examStart, examEnd, schedule, Collections.emptyList()));
        assertNull(ScheduleRules.findOverlappingOccurrence(
                examStart, Instant.parse("2026-10-18T17:30:00Z"), schedule, Collections.emptyList()));

        ScheduleException cancelled = new ScheduleException(1, "2026-10-19", null, null, null);
        assertNull(ScheduleRules.findOverlappingOccurrence(
                examStart, examEnd, schedule, Collections.singletonList(cancelled)));

        ScheduleException moved = new ScheduleException(1, "2026-10-19", "2026-10-20", 30, 90);
        assertNull(ScheduleRules.findOverlappingOccurrence(
                examStart, examEnd, schedule, Collections.singletonList(moved)));
        ScheduleRules.Conflict conflict = ScheduleRules.findOverlappingOccurrence(
                examStart.plusSeconds(86400), examEnd.plusSeconds(86400), schedule,
                Collections.singletonList(moved));
        assertNotNull(conflict);
        assertEquals(LocalDate.parse("2026-10-20"), conflict.date);
    }
}
