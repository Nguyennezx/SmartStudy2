package com.example.smartstudy.home.data;

import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.schedule.data.ScheduleOccurrence;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Chọn buổi đang học/tiếp theo, không lặp thẻ nổi bật trong danh sách. */
public final class TodayAgenda {
    public final ScheduleOccurrence featured;
    public final List<ScheduleOccurrence> remaining;
    private TodayAgenda(ScheduleOccurrence featured, List<ScheduleOccurrence> remaining) {
        this.featured = featured; this.remaining = remaining;
    }
    public static TodayAgenda at(List<ScheduleOccurrence> lessons, Instant now, ZoneId zone) {
        LocalDate today = now.atZone(zone).toLocalDate();
        List<ScheduleOccurrence> upcoming = new ArrayList<>();
        for (ScheduleOccurrence lesson : lessons) {
            if (lesson.getDate().equals(today) && end(lesson, zone).isAfter(now)) upcoming.add(lesson);
        }
        upcoming.sort(Comparator.comparingInt(ScheduleOccurrence::getStartMinute)
                .thenComparingInt(ScheduleOccurrence::getEndMinute)
                .thenComparingLong(item -> item.getSchedule().getId()));
        ScheduleOccurrence featured = upcoming.isEmpty() ? null : upcoming.remove(0);
        return new TodayAgenda(featured, upcoming);
    }
    public static Instant start(ScheduleOccurrence lesson, ZoneId zone) {
        return lesson.getDate().atStartOfDay().plusMinutes(lesson.getStartMinute()).atZone(zone).toInstant();
    }
    public static Instant end(ScheduleOccurrence lesson, ZoneId zone) {
        return lesson.getDate().atStartOfDay().plusMinutes(lesson.getEndMinute()).atZone(zone).toInstant();
    }

    /** Ưu tiên toàn bộ ca thi hôm nay, rồi mới lấy một ca gần nhất từ ngày mai. */
    public static List<Exam> exams(List<Exam> all, LocalDate day, ZoneId zone) {
        long start = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        Comparator<Exam> byTime = Comparator.comparingLong((Exam exam) -> exam.startsAt)
                .thenComparingLong(exam -> exam.id);
        List<Exam> today = new ArrayList<>();
        Exam next = null;
        for (Exam exam : all) {
            if (exam.cancelled || exam.subjectArchived || exam.startsAt < start) continue;
            if (exam.startsAt < end) {
                today.add(exam);
            } else if (next == null || byTime.compare(exam, next) < 0) {
                next = exam;
            }
        }
        if (!today.isEmpty()) {
            today.sort(byTime);
            return today;
        }
        return next == null ? Collections.emptyList() : Collections.singletonList(next);
    }

    /** Danh sách Hôm nay đã xếp theo giờ, nên ca chưa kết thúc đầu tiên được làm nổi bật. */
    public static Exam featuredExam(List<Exam> exams, Instant now) {
        long nowMillis = now.toEpochMilli();
        for (Exam exam : exams) {
            if (exam.endsAt() > nowMillis) return exam;
        }
        return null;
    }
}
