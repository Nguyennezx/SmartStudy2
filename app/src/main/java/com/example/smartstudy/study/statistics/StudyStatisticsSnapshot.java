package com.example.smartstudy.study.statistics;

import java.time.ZoneId;
import java.util.Collections;
import java.util.List;

/** Dữ liệu tổng hợp thống kê bài tập và phiên học theo khoảng thời gian. */
public final class StudyStatisticsSnapshot {
    public static final class AssignmentSubjectStat {
        public final long subjectId;
        public final String subjectName;
        public final String colorHex;
        public final boolean archived;
        public final int totalCount;
        public final int doneCount;
        public final int overdueCount;

        public AssignmentSubjectStat(
                long subjectId,
                String subjectName,
                String colorHex,
                boolean archived,
                int totalCount,
                int doneCount,
                int overdueCount) {
            this.subjectId = subjectId;
            this.subjectName = subjectName;
            this.colorHex = colorHex;
            this.archived = archived;
            this.totalCount = totalCount;
            this.doneCount = doneCount;
            this.overdueCount = overdueCount;
        }
    }

    public static final class StudySubjectStat {
        public final long subjectId;
        public final String subjectName;
        public final String colorHex;
        public final boolean archived;
        public final long focusSeconds;
        public final int sessionCount;

        public StudySubjectStat(
                long subjectId,
                String subjectName,
                String colorHex,
                boolean archived,
                long focusSeconds,
                int sessionCount) {
            this.subjectId = subjectId;
            this.subjectName = subjectName;
            this.colorHex = colorHex;
            this.archived = archived;
            this.focusSeconds = focusSeconds;
            this.sessionCount = sessionCount;
        }
    }

    public static final class SessionHistoryItem {
        public final long id;
        public final long subjectId;
        public final String subjectName;
        public final String colorHex;
        public final boolean archived;
        public final String mode;
        public final String goal;
        public final String status;
        public final Long startedAtMs;
        public final Long endedAtMs;
        public final int focusSeconds;

        public SessionHistoryItem(
                long id,
                long subjectId,
                String subjectName,
                String colorHex,
                boolean archived,
                String mode,
                String goal,
                String status,
                Long startedAtMs,
                Long endedAtMs,
                int focusSeconds) {
            this.id = id;
            this.subjectId = subjectId;
            this.subjectName = subjectName;
            this.colorHex = colorHex;
            this.archived = archived;
            this.mode = mode;
            this.goal = goal;
            this.status = status;
            this.startedAtMs = startedAtMs;
            this.endedAtMs = endedAtMs;
            this.focusSeconds = focusSeconds;
        }
    }

    public final int rangeMode;
    public final ZoneId zone;
    public final int dailyGoalMinutes;
    public final long rangeGoalSeconds;

    public final int todoCount;
    public final int inProgressCount;
    public final int doneCount;
    public final int overdueCount;
    public final int upcomingCount;
    public final int highOpenCount;
    public final int mediumOpenCount;
    public final int lowOpenCount;
    public final List<AssignmentSubjectStat> assignmentBySubject;

    public final long totalFocusSeconds;
    public final long todayFocusSeconds;
    public final int totalSessions;
    public final int completedSessions;
    public final int cancelledSessions;
    public final int interruptedSessions;
    public final List<StudyStatisticsRules.DailyPoint> lastSevenDays;
    public final List<StudySubjectStat> studyBySubject;
    public final List<SessionHistoryItem> historyItems;

    public StudyStatisticsSnapshot(
            int rangeMode,
            ZoneId zone,
            int dailyGoalMinutes,
            long rangeGoalSeconds,
            int todoCount,
            int inProgressCount,
            int doneCount,
            int overdueCount,
            int upcomingCount,
            int highOpenCount,
            int mediumOpenCount,
            int lowOpenCount,
            List<AssignmentSubjectStat> assignmentBySubject,
            long totalFocusSeconds,
            long todayFocusSeconds,
            int totalSessions,
            int completedSessions,
            int cancelledSessions,
            int interruptedSessions,
            List<StudyStatisticsRules.DailyPoint> lastSevenDays,
            List<StudySubjectStat> studyBySubject,
            List<SessionHistoryItem> historyItems) {
        this.rangeMode = rangeMode;
        this.zone = zone;
        this.dailyGoalMinutes = dailyGoalMinutes;
        this.rangeGoalSeconds = rangeGoalSeconds;
        this.todoCount = todoCount;
        this.inProgressCount = inProgressCount;
        this.doneCount = doneCount;
        this.overdueCount = overdueCount;
        this.upcomingCount = upcomingCount;
        this.highOpenCount = highOpenCount;
        this.mediumOpenCount = mediumOpenCount;
        this.lowOpenCount = lowOpenCount;
        this.assignmentBySubject = Collections.unmodifiableList(assignmentBySubject);
        this.totalFocusSeconds = totalFocusSeconds;
        this.todayFocusSeconds = todayFocusSeconds;
        this.totalSessions = totalSessions;
        this.completedSessions = completedSessions;
        this.cancelledSessions = cancelledSessions;
        this.interruptedSessions = interruptedSessions;
        this.lastSevenDays = Collections.unmodifiableList(lastSevenDays);
        this.studyBySubject = Collections.unmodifiableList(studyBySubject);
        this.historyItems = Collections.unmodifiableList(historyItems);
    }

    public int totalAssignments() {
        return todoCount + inProgressCount + doneCount;
    }

    public int openAssignments() {
        return todoCount + inProgressCount;
    }

    public int assignmentCompletionPercent() {
        return StudyStatisticsRules.percent(doneCount, totalAssignments());
    }
}
