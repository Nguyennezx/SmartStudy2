package com.example.smartstudy.assignment.data;

import java.util.ArrayList;
import java.util.List;

/** Quy tắc nghiệp vụ thuần Java cho bài tập, ràng buộc SQLite và bộ lọc danh sách. */
public final class AssignmentRules {
    public static final int FILTER_ALL = 0;
    public static final int FILTER_TODO = 1;
    public static final int FILTER_IN_PROGRESS = 2;
    public static final int FILTER_DONE = 3;
    public static final int FILTER_UPCOMING = 4;
    public static final int FILTER_OVERDUE = 5;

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
        if (subjectId <= 0) {
            throw new IllegalArgumentException("Vui lòng chọn môn học.");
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
        List<Assignment> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (Assignment assignment : source) {
            if (subjectIdFilter > 0 && assignment.getSubjectId() != subjectIdFilter) {
                continue;
            }
            if (matchesFilter(assignment, filterMode, nowMs)) {
                result.add(assignment);
            }
        }
        return result;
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
