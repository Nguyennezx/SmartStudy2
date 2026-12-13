package com.example.smartstudy.assignment.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Quy tắc nghiệp vụ thuần Java cho bài tập, ràng buộc SQLite và bộ lọc danh sách. */
public final class AssignmentRules {
    public static final long SUBJECT_GENERAL_UNSPECIFIED = 0L;

    public static final int FILTER_ALL = 0;
    public static final int FILTER_TODO = 1;
    public static final int FILTER_IN_PROGRESS = 2;
    public static final int FILTER_DONE = 3;
    public static final int FILTER_UPCOMING = 4;
    public static final int FILTER_OVERDUE = 5;

    public static final int SORT_DUE_ASC = 0;
    public static final int SORT_PRIORITY_DESC = 1;
    public static final int SORT_NEWEST = 2;

    public static final int MAX_REMIND_BEFORE_MINUTES = 10080;
    public static final long UPCOMING_WINDOW_MS = 7L * 24 * 60 * 60 * 1000;
    public static final long REMINDER_EXPIRY_GRACE_MS = 15L * 60 * 1000;

    private AssignmentRules() {
    }

    public static String normalizeTitle(String title) {
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập tên bài tập.");
        }
        return title.trim();
    }

    public static String normalizeDescription(String description) {
        if (description == null) {
            return null;
        }
        String trimmed = description.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String normalizePriority(String priority) {
        if (Assignment.PRIORITY_LOW.equals(priority)
                || Assignment.PRIORITY_MEDIUM.equals(priority)
                || Assignment.PRIORITY_HIGH.equals(priority)) {
            return priority;
        }
        throw new IllegalArgumentException("Mức độ ưu tiên không hợp lệ.");
    }

    public static String normalizeStatus(String status) {
        if (Assignment.STATUS_TODO.equals(status)
                || Assignment.STATUS_IN_PROGRESS.equals(status)
                || Assignment.STATUS_DONE.equals(status)) {
            return status;
        }
        throw new IllegalArgumentException("Trạng thái bài tập không hợp lệ.");
    }

    /** Chuyển vòng trạng thái nhanh: Chưa làm -> Đang làm -> Hoàn thành -> Chưa làm. */
    public static String nextStatus(String currentStatus) {
        if (Assignment.STATUS_TODO.equals(currentStatus)) {
            return Assignment.STATUS_IN_PROGRESS;
        }
        if (Assignment.STATUS_IN_PROGRESS.equals(currentStatus)) {
            return Assignment.STATUS_DONE;
        }
        return Assignment.STATUS_TODO;
    }

    /** Đảm bảo ràng buộc completed_at_ms luôn khớp với status trong bảng assignments. */
    public static Long resolveCompletedAtMs(String status, Long existingCompletedAtMs, long nowMs) {
        String normalizedStatus = normalizeStatus(status);
        if (Assignment.STATUS_DONE.equals(normalizedStatus)) {
            if (existingCompletedAtMs != null && existingCompletedAtMs >= 0) {
                return existingCompletedAtMs;
            }
            return Math.max(0L, nowMs);
        }
        return null;
    }

    /** Nếu không đặt hạn nộp thì tự xóa nhắc trước hạn để khớp CHECK constraint. */
    public static Integer resolveRemindBeforeMinutes(Long dueAtMs, Integer remindBeforeMinutes) {
        if (dueAtMs == null || remindBeforeMinutes == null) {
            return null;
        }
        if (remindBeforeMinutes < 0 || remindBeforeMinutes > MAX_REMIND_BEFORE_MINUTES) {
            throw new IllegalArgumentException("Thời gian nhắc phải từ 0 đến 10080 phút.");
        }
        return remindBeforeMinutes;
    }

    public static void validateForSave(
            long subjectId,
            String title,
            Long dueAtMs,
            String priority,
            String status,
            Integer remindBeforeMinutes) {
        if (subjectId < 0) {
            throw new IllegalArgumentException("Môn học không hợp lệ.");
        }
        normalizeTitle(title);
        if (dueAtMs != null && dueAtMs < 0) {
            throw new IllegalArgumentException("Hạn nộp không hợp lệ.");
        }
        normalizePriority(priority);
        normalizeStatus(status);
        resolveRemindBeforeMinutes(dueAtMs, remindBeforeMinutes);
    }

    /** Bài tập không có hạn nộp không bao giờ bị tính là quá hạn. */
    public static boolean isOverdue(Assignment assignment, long nowMs) {
        return assignment != null
                && !assignment.isDone()
                && assignment.getDueAtMs() != null
                && assignment.getDueAtMs() < nowMs;
    }

    public static boolean isUpcoming(Assignment assignment, long nowMs) {
        return assignment != null
                && !assignment.isDone()
                && assignment.getDueAtMs() != null
                && assignment.getDueAtMs() >= nowMs
                && assignment.getDueAtMs() <= nowMs + UPCOMING_WINDOW_MS;
    }

    public static List<Assignment> filter(
            List<Assignment> source,
            int filterMode,
            long subjectIdFilter,
            long nowMs) {
        return filterAndSort(source, filterMode, subjectIdFilter, null, SORT_DUE_ASC, nowMs);
    }

    public static List<Assignment> filterAndSort(
            List<Assignment> source,
            int filterMode,
            long subjectIdFilter,
            String searchQuery,
            int sortMode,
            long nowMs) {
        List<Assignment> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        String query = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        for (Assignment assignment : source) {
            if (subjectIdFilter > 0 && assignment.getSubjectId() != subjectIdFilter) {
                continue;
            }
            if (!matchesFilter(assignment, filterMode, nowMs)) {
                continue;
            }
            if (!query.isEmpty() && !matchesSearch(assignment, query)) {
                continue;
            }
            result.add(assignment);
        }
        Collections.sort(result, (a, b) -> compareAssignments(a, b, sortMode));
        return result;
    }

    private static boolean matchesSearch(Assignment assignment, String lowerQuery) {
        if (assignment.getTitle().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        String desc = assignment.getDescription();
        if (desc != null && desc.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        return assignment.getSubjectName().toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    private static int compareAssignments(Assignment a, Assignment b, int sortMode) {
        if (sortMode == SORT_NEWEST) {
            int createdCmp = Long.compare(b.getCreatedAtMs(), a.getCreatedAtMs());
            return createdCmp != 0 ? createdCmp : Long.compare(b.getId(), a.getId());
        }
        int doneCmp = Boolean.compare(a.isDone(), b.isDone());
        if (doneCmp != 0) {
            return doneCmp;
        }
        if (sortMode == SORT_PRIORITY_DESC) {
            int priorityCmp = Integer.compare(priorityRank(a.getPriority()), priorityRank(b.getPriority()));
            if (priorityCmp != 0) {
                return priorityCmp;
            }
            int dueCmp = compareDueAsc(a.getDueAtMs(), b.getDueAtMs());
            return dueCmp != 0 ? dueCmp : Long.compare(b.getId(), a.getId());
        }
        int dueCmp = compareDueAsc(a.getDueAtMs(), b.getDueAtMs());
        if (dueCmp != 0) {
            return dueCmp;
        }
        int priorityCmp = Integer.compare(priorityRank(a.getPriority()), priorityRank(b.getPriority()));
        return priorityCmp != 0 ? priorityCmp : Long.compare(b.getId(), a.getId());
    }

    private static int compareDueAsc(Long aDue, Long bDue) {
        if (aDue == null && bDue == null) {
            return 0;
        }
        if (aDue == null) {
            return 1;
        }
        if (bDue == null) {
            return -1;
        }
        return Long.compare(aDue, bDue);
    }

    private static int priorityRank(String priority) {
        if (Assignment.PRIORITY_HIGH.equals(priority)) {
            return 0;
        }
        if (Assignment.PRIORITY_MEDIUM.equals(priority)) {
            return 1;
        }
        return 2;
    }

    public static String formatRelativeCountdown(long dueAtMs, long nowMs) {
        long diffMs = dueAtMs - nowMs;
        if (diffMs >= 0) {
            if (diffMs < 60_000L) {
                return "còn dưới 1 phút";
            }
            if (diffMs < 3_600_000L) {
                return "còn " + (diffMs / 60_000L) + " phút";
            }
            if (diffMs < 86_400_000L) {
                return "còn " + (diffMs / 3_600_000L) + " giờ";
            }
            return "còn " + (diffMs / 86_400_000L) + " ngày";
        }
        long pastMs = -diffMs;
        if (pastMs < 60_000L) {
            return "Quá hạn dưới 1 phút";
        }
        if (pastMs < 3_600_000L) {
            return "Quá hạn " + (pastMs / 60_000L) + " phút";
        }
        if (pastMs < 86_400_000L) {
            return "Quá hạn " + (pastMs / 3_600_000L) + " giờ";
        }
        return "Quá hạn " + (pastMs / 86_400_000L) + " ngày";
    }

    private static boolean matchesFilter(Assignment assignment, int filterMode, long nowMs) {
        switch (filterMode) {
            case FILTER_TODO:
                return Assignment.STATUS_TODO.equals(assignment.getStatus());
            case FILTER_IN_PROGRESS:
                return Assignment.STATUS_IN_PROGRESS.equals(assignment.getStatus());
            case FILTER_DONE:
                return Assignment.STATUS_DONE.equals(assignment.getStatus());
            case FILTER_UPCOMING:
                return isUpcoming(assignment, nowMs);
            case FILTER_OVERDUE:
                return isOverdue(assignment, nowMs);
            case FILTER_ALL:
            default:
                return true;
        }
    }

    public static Long computeReminderTriggerMs(Assignment assignment) {
        if (assignment == null
                || assignment.isDone()
                || assignment.isSubjectArchived()
                || assignment.getDueAtMs() == null
                || assignment.getRemindBeforeMinutes() == null) {
            return null;
        }
        return Math.max(0L, assignment.getDueAtMs() - assignment.getRemindBeforeMinutes() * 60_000L);
    }

    public static boolean shouldScheduleReminder(Assignment assignment, long nowMs) {
        Long triggerMs = computeReminderTriggerMs(assignment);
        return triggerMs != null && nowMs <= assignment.getDueAtMs() + REMINDER_EXPIRY_GRACE_MS;
    }
}
