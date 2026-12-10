package com.example.smartstudy.assignment.data;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AssignmentRulesTest {
    private static final long NOW = 1_700_000_000_000L;

    @Test
    public void normalizeTitle_trimsValidAndRejectsBlank() {
        assertEquals("Nộp báo cáo", AssignmentRules.normalizeTitle("  Nộp báo cáo  "));
    }

    @Test(expected = IllegalArgumentException.class)
    public void normalizeTitle_rejectsEmpty() {
        AssignmentRules.normalizeTitle("   ");
    }

    @Test(expected = IllegalArgumentException.class)
    public void validateForSave_rejectsInvalidSubject() {
        AssignmentRules.validateForSave(
                0L, "Bài tập 1", null, Assignment.PRIORITY_MEDIUM, Assignment.STATUS_TODO, null);
    }

    @Test
    public void resolveCompletedAtMs_enforcesStatusInvariant() {
        assertNull(AssignmentRules.resolveCompletedAtMs(Assignment.STATUS_TODO, 12345L, NOW));
        assertNull(AssignmentRules.resolveCompletedAtMs(Assignment.STATUS_IN_PROGRESS, 12345L, NOW));
        assertEquals(Long.valueOf(NOW),
                AssignmentRules.resolveCompletedAtMs(Assignment.STATUS_DONE, null, NOW));
        assertEquals(Long.valueOf(12345L),
                AssignmentRules.resolveCompletedAtMs(Assignment.STATUS_DONE, 12345L, NOW));
    }

    @Test
    public void resolveRemindBeforeMinutes_clearsWhenNoDeadline() {
        assertNull(AssignmentRules.resolveRemindBeforeMinutes(null, 60));
        assertEquals(Integer.valueOf(30),
                AssignmentRules.resolveRemindBeforeMinutes(NOW + 3_600_000L, 30));
    }

    @Test(expected = IllegalArgumentException.class)
    public void resolveRemindBeforeMinutes_rejectsOutOfRange() {
        AssignmentRules.resolveRemindBeforeMinutes(
                NOW + 3_600_000L, AssignmentRules.MAX_REMIND_BEFORE_MINUTES + 1);
    }

    @Test
    public void noDeadlineAssignment_isNeverOverdueOrUpcoming() {
        Assignment noDue = sample(1L, 10L, null, Assignment.STATUS_TODO, null, false);
        assertFalse(AssignmentRules.isOverdue(noDue, NOW));
        assertFalse(AssignmentRules.isUpcoming(noDue, NOW));
    }

    @Test
    public void overdueAndUpcoming_followDeadlineAndStatusRules() {
        Assignment overdue = sample(1L, 10L, NOW - 60_000L, Assignment.STATUS_IN_PROGRESS, 30, false);
        Assignment donePast = sample(2L, 10L, NOW - 60_000L, Assignment.STATUS_DONE, 30, false);
        Assignment upcoming = sample(3L, 20L, NOW + 3_600_000L, Assignment.STATUS_TODO, 60, false);
        Assignment farFuture = sample(4L, 20L, NOW + AssignmentRules.UPCOMING_WINDOW_MS + 60_000L,
                Assignment.STATUS_TODO, 60, false);

        assertTrue(AssignmentRules.isOverdue(overdue, NOW));
        assertFalse(AssignmentRules.isOverdue(donePast, NOW));
        assertTrue(AssignmentRules.isUpcoming(upcoming, NOW));
        assertFalse(AssignmentRules.isUpcoming(farFuture, NOW));

        List<Assignment> all = Arrays.asList(overdue, donePast, upcoming, farFuture);
        assertEquals(1, AssignmentRules.filter(all, AssignmentRules.FILTER_OVERDUE, 0L, NOW).size());
        assertEquals(1, AssignmentRules.filter(all, AssignmentRules.FILTER_UPCOMING, 0L, NOW).size());
        assertEquals(2, AssignmentRules.filter(all, AssignmentRules.FILTER_ALL, 20L, NOW).size());
        assertEquals(1, AssignmentRules.filter(all, AssignmentRules.FILTER_DONE, 10L, NOW).size());
    }

    @Test
    public void reminderScheduling_respectsDoneArchivedAndGraceWindow() {
        Assignment active = sample(1L, 10L, NOW + 3_600_000L, Assignment.STATUS_TODO, 30, false);
        Long trigger = AssignmentRules.computeReminderTriggerMs(active);
        assertNotNull(trigger);
        assertEquals(Long.valueOf(NOW + 1_800_000L), trigger);
        assertTrue(AssignmentRules.shouldScheduleReminder(active, NOW));

        Assignment done = sample(2L, 10L, NOW + 3_600_000L, Assignment.STATUS_DONE, 30, false);
        assertNull(AssignmentRules.computeReminderTriggerMs(done));
        assertFalse(AssignmentRules.shouldScheduleReminder(done, NOW));

        Assignment archivedSubject = sample(3L, 10L, NOW + 3_600_000L, Assignment.STATUS_TODO, 30, true);
        assertNull(AssignmentRules.computeReminderTriggerMs(archivedSubject));

        Assignment expiredPastGrace = sample(
                4L, 10L, NOW - AssignmentRules.REMINDER_EXPIRY_GRACE_MS - 1_000L,
                Assignment.STATUS_TODO, 30, false);
        assertFalse(AssignmentRules.shouldScheduleReminder(expiredPastGrace, NOW));
    }

    private static Assignment sample(
            long id,
            long subjectId,
            Long dueAtMs,
            String status,
            Integer remindMinutes,
            boolean subjectArchived) {
        return new Assignment(
                id,
                subjectId,
                "Môn " + subjectId,
                "#6C7EE1",
                subjectArchived,
                "Bài tập " + id,
                null,
                dueAtMs,
                Assignment.PRIORITY_MEDIUM,
                status,
                Assignment.STATUS_DONE.equals(status) ? NOW : null,
                remindMinutes,
                NOW - 10_000L,
                NOW - 10_000L);
    }
}
