package com.example.smartstudy.exam.data;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExamRulesTest {
    private final long start = Instant.parse("2026-11-25T01:00:00Z").toEpochMilli();
    private Exam exam(long id, long when, int duration, boolean cancelled) {
        return new Exam(id, 1, "Thi cuối kỳ", when, duration, "B201", "", 30, cancelled);
    }
    @Test public void adjacentExamsAreAllowedAndPartialOverlapIsDetected() {
        Exam first = exam(1, start, 90, false);
        assertFalse(ExamRules.overlaps(first, exam(2, first.endsAt(), 60, false)));
        assertTrue(ExamRules.overlaps(first, exam(2, first.endsAt() - 1, 60, false)));
        assertFalse(ExamRules.overlaps(first, exam(2, start, 90, true)));
        Exam archived = exam(3, start, 60, false);
        archived.subjectArchived = true;
        assertFalse(ExamRules.overlaps(first, archived));
    }
    @Test public void ongoingIsUpcomingUntilExactEndAndCancelledHasOwnFilter() {
        Exam ongoing = exam(1, start, 90, false);
        Exam cancelled = exam(2, start, 90, true);
        assertTrue(ExamRules.matches(ongoing, ExamRules.UPCOMING, start));
        assertFalse(ExamRules.matches(ongoing, ExamRules.UPCOMING, ongoing.endsAt()));
        assertTrue(ExamRules.matches(ongoing, ExamRules.PAST, ongoing.endsAt()));
        assertFalse(ExamRules.matches(cancelled, ExamRules.UPCOMING, start - 1));
        assertTrue(ExamRules.matches(cancelled, ExamRules.CANCELLED, start - 1));
    }
    @Test public void sortAndArchivePolicyKeepOldExamHistory() {
        Exam future = exam(1, start + 600000, 90, false);
        Exam nearer = exam(2, start, 90, false);
        assertEquals(2, ExamRules.filter(Arrays.asList(future, nearer), ExamRules.UPCOMING, start - 1).get(0).id);
        nearer.subjectArchived = true;
        assertEquals(1, ExamRules.filter(Arrays.asList(future, nearer), ExamRules.UPCOMING, start - 1).size());
        assertTrue(ExamRules.matches(nearer, ExamRules.PAST, nearer.endsAt()));
    }
    @Test public void reminderTriggerAndExpiryRespectCancellationAndMissingReminder() {
        Exam active = exam(1, start, 90, false);
        assertEquals(start - 30 * 60000L, ExamRules.triggerAt(active));
        assertTrue(ExamRules.canRemind(active, start + 9 * 60000L));
        assertFalse(ExamRules.canRemind(active, start + 10 * 60000L));
        assertFalse(ExamRules.canRemind(exam(2, start, 90, true), start));
        assertFalse(ExamRules.canRemind(new Exam(3, 1, "Thi", start, 90, "", "", null, false), start));
    }

    @Test public void semesterFilterUsesIdsAndAllSemestersIncludesUnassignedExams() {
        Exam first = exam(1, start, 60, false);
        Exam second = exam(2, start, 60, false);
        first.semesterId = 11L;
        second.semesterId = 12L;
        first.semesterName = second.semesterName = "Học kỳ 1";
        Exam unassigned = exam(3, start, 60, false);
        Exam cancelled = exam(4, start, 60, true);
        cancelled.semesterId = first.semesterId;

        assertEquals(Arrays.asList(first, second, unassigned),
                ExamRules.filter(Arrays.asList(first, second, unassigned, cancelled), ExamRules.UPCOMING, start));
        assertEquals(Arrays.asList(first),
                ExamRules.filter(Arrays.asList(first, second, unassigned, cancelled), ExamRules.UPCOMING, start, 11L));
        assertEquals(Arrays.asList(second),
                ExamRules.filter(Arrays.asList(first, second, unassigned, cancelled), ExamRules.PAST, second.endsAt(), 12L));
        assertEquals(Arrays.asList(cancelled),
                ExamRules.filter(Arrays.asList(first, second, unassigned, cancelled), ExamRules.CANCELLED, start, 11L));
    }

    @Test public void upcomingGroupsPrioritizeTodayAndTomorrowAcrossWeekBoundaries() {
        LocalDate saturday = LocalDate.of(2026, 12, 12);
        LocalDate sunday = saturday.plusDays(1);
        assertEquals(ExamRules.UpcomingGroup.TODAY, ExamRules.upcomingGroup(saturday.minusDays(1), saturday));
        assertEquals(ExamRules.UpcomingGroup.TODAY, ExamRules.upcomingGroup(saturday, saturday));
        assertEquals(ExamRules.UpcomingGroup.TOMORROW, ExamRules.upcomingGroup(sunday, saturday));
        assertEquals(ExamRules.UpcomingGroup.TOMORROW, ExamRules.upcomingGroup(sunday.plusDays(1), sunday));
        assertEquals(ExamRules.UpcomingGroup.THIS_WEEK, ExamRules.upcomingGroup(sunday, saturday.minusDays(2)));
        assertEquals(ExamRules.UpcomingGroup.NEXT_WEEK, ExamRules.upcomingGroup(sunday.plusWeeks(1), saturday));
        assertEquals(ExamRules.UpcomingGroup.LATER, ExamRules.upcomingGroup(sunday.plusWeeks(1).plusDays(1), saturday));
    }

    @Test public void relativeDayUsesAppTimeZoneAndDoesNotNeedSemester() {
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        Exam next = exam(1, Instant.parse("2026-11-24T17:30:00Z").toEpochMilli(), 90, false);
        long now = Instant.parse("2026-11-24T16:59:00Z").toEpochMilli();
        assertEquals("Ngày mai", ExamRules.relativeLabel(next, now, zone));
        assertEquals("Hôm nay", ExamRules.relativeLabel(next, now + 60000, zone));
    }
    @Test public void midnightExamEndCanBeNextDay() {
        Exam late = exam(1, Instant.parse("2026-11-24T16:30:00Z").toEpochMilli(), 90, false);
        assertEquals(Instant.parse("2026-11-24T18:00:00Z").toEpochMilli(), late.endsAt());
        assertTrue(ExamRules.matches(late, ExamRules.UPCOMING, late.endsAt() - 1));
    }
    @Test public void invalidSubjectTitleDurationAndReminderAreRejected() {
        ExamRules.validate(exam(1, start, 1440, false));
        reject(new Exam(0, 0, "Thi", start, 90, "", "", null, false));
        reject(new Exam(0, 1, " ", start, 90, "", "", null, false));
        reject(exam(0, start, 0, false));
        reject(exam(0, start, 1441, false));
        reject(exam(0, -1, 90, false));
        reject(new Exam(0, 1, "Thi", start, 90, "", "", 10081, false));
    }
    private void reject(Exam exam) {
        try { ExamRules.validate(exam); fail("Phải từ chối dữ liệu không hợp lệ"); }
        catch (IllegalArgumentException expected) { assertNotNull(expected.getMessage()); }
    }
}
