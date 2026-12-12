package com.example.smartstudy.exam.data;

import com.example.smartstudy.schedule.data.ScheduleCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public final class ExamRules {
    public static final int UPCOMING = 0;
    public static final int PAST = 1;
    public static final int CANCELLED = 2;

    public enum UpcomingGroup { TODAY, TOMORROW, THIS_WEEK, NEXT_WEEK, LATER }

    private ExamRules() { }

    public static void validate(Exam exam) {
        if (exam.subjectId <= 0) throw new IllegalArgumentException("Vui lòng chọn môn học.");
        if (exam.title == null || exam.title.trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập tên kỳ thi.");
        }
        if (exam.startsAt < 0 || exam.startsAt > 253402214399999L) {
            throw new IllegalArgumentException("Ngày giờ thi không hợp lệ.");
        }
        if (exam.durationMinutes < 1 || exam.durationMinutes > 1440) {
            throw new IllegalArgumentException("Thời lượng thi phải từ 1 đến 1440 phút.");
        }
        if (exam.reminderMinutes != null && (exam.reminderMinutes < 0 || exam.reminderMinutes > 10080)) {
            throw new IllegalArgumentException("Nhắc trước phải từ 0 đến 10080 phút.");
        }
    }

    public static boolean matches(Exam exam, int filter, long now) {
        if (filter == CANCELLED) return exam.cancelled;
        if (exam.cancelled) return false;
        if (filter == PAST) return exam.endsAt() <= now;
        return !exam.subjectArchived && exam.endsAt() > now;
    }

    public static List<Exam> filter(List<Exam> exams, int filter, long now) {
        return filter(exams, filter, now, null);
    }

    public static List<Exam> filter(List<Exam> exams, int filter, long now, Long semesterId) {
        List<Exam> result = new ArrayList<>();
        for (Exam exam : exams) {
            if ((semesterId == null || semesterId.equals(exam.semesterId)) && matches(exam, filter, now)) {
                result.add(exam);
            }
        }
        result.sort((left, right) -> Long.compare(left.startsAt, right.startsAt));
        if (filter == PAST) java.util.Collections.reverse(result);
        return result;
    }

    public static UpcomingGroup upcomingGroup(LocalDate examDate, LocalDate today) {
        if (!examDate.isAfter(today)) return UpcomingGroup.TODAY;
        if (examDate.equals(today.plusDays(1))) return UpcomingGroup.TOMORROW;
        LocalDate nextMonday = ScheduleCalendar.weekStart(today).plusWeeks(1);
        if (examDate.isBefore(nextMonday)) return UpcomingGroup.THIS_WEEK;
        if (examDate.isBefore(nextMonday.plusWeeks(1))) return UpcomingGroup.NEXT_WEEK;
        return UpcomingGroup.LATER;
    }

    public static boolean overlaps(Exam left, Exam right) {
        return !left.cancelled && !right.cancelled && !left.subjectArchived && !right.subjectArchived
                && left.startsAt < right.endsAt() && right.startsAt < left.endsAt();
    }

    public static long triggerAt(Exam exam) {
        return exam.startsAt - exam.reminderMinutes * 60000L;
    }

    public static boolean canRemind(Exam exam, long now) {
        return !exam.cancelled && !exam.subjectArchived && exam.reminderMinutes != null
                && now < Math.min(exam.endsAt(), exam.startsAt + 10 * 60000L);
    }

    public static String relativeLabel(Exam exam, long now, ZoneId zone) {
        if (exam.cancelled) return "Đã hủy";
        if (exam.endsAt() <= now) return "Đã qua";
        if (exam.startsAt <= now) return "Đang thi";
        long days = java.time.temporal.ChronoUnit.DAYS.between(
                Instant.ofEpochMilli(now).atZone(zone).toLocalDate(),
                Instant.ofEpochMilli(exam.startsAt).atZone(zone).toLocalDate());
        if (days == 0) return "Hôm nay";
        if (days == 1) return "Ngày mai";
        return "Còn " + days + " ngày";
    }
}
