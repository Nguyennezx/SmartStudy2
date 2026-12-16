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

    @Test
    public void validateForSave_allowsGeneralSubjectAndRejectsNegative() {
        AssignmentRules.validateForSave(
                AssignmentRules.SUBJECT_GENERAL_UNSPECIFIED,
                "Bài tập 1",
                null,
                Assignment.PRIORITY_MEDIUM,
                Assignment.STATUS_TODO,
                null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validateForSave_rejectsNegativeSubject() {
        AssignmentRules.validateForSave(
                -1L, "Bài tập 1", null, Assignment.PRIORITY_MEDIUM, Assignment.STATUS_TODO, null);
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

    @Test
    public void filterAndSort_supportsSearchAndAllSortModes() {
        Assignment lowEarly = new Assignment(
                1L, 10L, "Giải tích", "#6C7EE1", false,
                "Bài tập tích phân", "Làm câu 1 đến 5", NOW + 3_600_000L,
                Assignment.PRIORITY_LOW, Assignment.STATUS_TODO, null, null, 100L, 100L);
        Assignment highLate = new Assignment(
                2L, 20L, "Lập trình", "#5EA2E0", false,
                "Lab Android", "Hoàn thiện ListView", NOW + 7_200_000L,
                Assignment.PRIORITY_HIGH, Assignment.STATUS_IN_PROGRESS, null, null, 300L, 300L);
        Assignment doneHigh = new Assignment(
                3L, 20L, "Lập trình", "#5EA2E0", false,
                "Quiz chương 2", null, NOW + 1_800_000L,
                Assignment.PRIORITY_HIGH, Assignment.STATUS_DONE, NOW, null, 200L, 200L);

        List<Assignment> source = Arrays.asList(lowEarly, highLate, doneHigh);

        List<Assignment> searchDesc = AssignmentRules.filterAndSort(
                source, AssignmentRules.FILTER_ALL, 0L, "listview", AssignmentRules.SORT_DUE_ASC, NOW);
        assertEquals(1, searchDesc.size());
        assertEquals(2L, searchDesc.get(0).getId());

        List<Assignment> byDue = AssignmentRules.filterAndSort(
                source, AssignmentRules.FILTER_ALL, 0L, "", AssignmentRules.SORT_DUE_ASC, NOW);
        assertEquals(1L, byDue.get(0).getId());
        assertEquals(2L, byDue.get(1).getId());
        assertEquals(3L, byDue.get(2).getId());

        List<Assignment> byPriority = AssignmentRules.filterAndSort(
                source, AssignmentRules.FILTER_ALL, 0L, "", AssignmentRules.SORT_PRIORITY_DESC, NOW);
        assertEquals(2L, byPriority.get(0).getId());
        assertEquals(1L, byPriority.get(1).getId());
        assertEquals(3L, byPriority.get(2).getId());

        List<Assignment> byNewest = AssignmentRules.filterAndSort(
                source, AssignmentRules.FILTER_ALL, 0L, "", AssignmentRules.SORT_NEWEST, NOW);
        assertEquals(2L, byNewest.get(0).getId());
        assertEquals(3L, byNewest.get(1).getId());
        assertEquals(1L, byNewest.get(2).getId());
    }

    @Test
    public void formatRelativeCountdown_handlesUpcomingAndOverdue() {
        assertEquals("còn dưới 1 phút", AssignmentRules.formatRelativeCountdown(NOW + 30_000L, NOW));
        assertEquals("còn 15 phút", AssignmentRules.formatRelativeCountdown(NOW + 15 * 60_000L, NOW));
        assertEquals("còn 3 giờ", AssignmentRules.formatRelativeCountdown(NOW + 3 * 3_600_000L, NOW));
        assertEquals("còn 2 ngày", AssignmentRules.formatRelativeCountdown(NOW + 2 * 86_400_000L, NOW));

        assertEquals("Quá hạn dưới 1 phút", AssignmentRules.formatRelativeCountdown(NOW - 30_000L, NOW));
        assertEquals("Quá hạn 20 phút", AssignmentRules.formatRelativeCountdown(NOW - 20 * 60_000L, NOW));
        assertEquals("Quá hạn 4 giờ", AssignmentRules.formatRelativeCountdown(NOW - 4 * 3_600_000L, NOW));
        assertEquals("Quá hạn 3 ngày", AssignmentRules.formatRelativeCountdown(NOW - 3 * 86_400_000L, NOW));
    }

    @Test
    public void nextStatus_cyclesTodoInProgressDone() {
        assertEquals(Assignment.STATUS_IN_PROGRESS, AssignmentRules.nextStatus(Assignment.STATUS_TODO));
        assertEquals(Assignment.STATUS_DONE, AssignmentRules.nextStatus(Assignment.STATUS_IN_PROGRESS));
        assertEquals(Assignment.STATUS_TODO, AssignmentRules.nextStatus(Assignment.STATUS_DONE));
    }

    @Test
    public void reminderKey_includesAssignmentIdAndHandlesMissingDueOrRemind() {
        Assignment first = sample(1L, 10L, NOW + 3_600_000L, Assignment.STATUS_TODO, 30, false);
        Assignment second = sample(2L, 10L, NOW + 3_600_000L, Assignment.STATUS_TODO, 30, false);
        assertEquals("1:" + (NOW + 3_600_000L) + ":30", first.reminderKey());
        assertEquals("2:" + (NOW + 3_600_000L) + ":30", second.reminderKey());
        assertFalse(first.reminderKey().equals(second.reminderKey()));

        Assignment noDue = sample(3L, 10L, null, Assignment.STATUS_TODO, 30, false);
        Assignment noRemind = sample(4L, 10L, NOW + 3_600_000L, Assignment.STATUS_TODO, null, false);
        assertEquals("", noDue.reminderKey());
        assertEquals("", noRemind.reminderKey());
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
