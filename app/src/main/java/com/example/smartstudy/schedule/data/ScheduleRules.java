package com.example.smartstudy.schedule.data;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Quy tắc ngày/giờ tách khỏi giao diện để kiểm thử được bằng Java. */
public final class ScheduleRules {
    private ScheduleRules() {
    }

    public static void validate(Schedule schedule) {
        if (schedule.getSubjectId() <= 0) {
            throw new IllegalArgumentException("Vui lòng chọn môn học.");
        }
        if (schedule.getDayOfWeek() < 1 || schedule.getDayOfWeek() > 7) {
            throw new IllegalArgumentException("Thứ trong tuần không hợp lệ.");
        }
        if (schedule.getStartMinute() < 0 || schedule.getStartMinute() > 1439
                || schedule.getEndMinute() < 1 || schedule.getEndMinute() > 1440
                || schedule.getEndMinute() <= schedule.getStartMinute()) {
            throw new IllegalArgumentException("Giờ kết thúc phải sau giờ bắt đầu trong cùng ngày.");
        }
        try {
            LocalDate first = LocalDate.parse(schedule.getValidFrom());
            LocalDate last = LocalDate.parse(schedule.getValidTo());
            ZoneId.of(schedule.getTimeZoneId());
            if (first.getYear() < 1 || last.getYear() > 9999 || last.isBefore(first)) {
                throw new IllegalArgumentException("Khoảng ngày áp dụng không hợp lệ.");
            }
            if (firstOccurrence(schedule).isAfter(last)) {
                throw new IllegalArgumentException("Khoảng ngày đã chọn không có buổi học vào thứ này.");
            }
        } catch (DateTimeException | NullPointerException error) {
            throw new IllegalArgumentException("Ngày hoặc múi giờ không hợp lệ.");
        }
        Integer reminder = schedule.getRemindBeforeMinutes();
        if (reminder != null && (reminder < 0 || reminder > 10080)) {
            throw new IllegalArgumentException("Nhắc trước phải nằm trong khoảng 0 đến 10080 phút.");
        }
    }

    public static LocalDate firstOccurrence(Schedule schedule) {
        return LocalDate.parse(schedule.getValidFrom()).with(
                TemporalAdjusters.nextOrSame(DayOfWeek.of(schedule.getDayOfWeek())));
    }

    static boolean isOriginalDate(Schedule schedule, LocalDate date) {
        return date.getDayOfWeek().getValue() == schedule.getDayOfWeek()
                && !date.isBefore(LocalDate.parse(schedule.getValidFrom()))
                && !date.isAfter(LocalDate.parse(schedule.getValidTo()));
    }

    static Conflict findOccurrenceConflict(Schedule source, LocalDate original, LocalDate date,
                                           int start, int end, List<Schedule> schedules,
                                           Map<Long, List<ScheduleException>> exceptions) {
        // Bỏ riêng buổi đang xử lý khỏi phép so sánh, vẫn kiểm tra các buổi cùng chuỗi.
        Map<Long, List<ScheduleException>> others = new HashMap<>(exceptions);
        List<ScheduleException> overrides = new ArrayList<>(exceptions.getOrDefault(
                source.getId(), Collections.emptyList()));
        overrides.removeIf(item -> item.originalDate.equals(original.toString()));
        overrides.add(new ScheduleException(source.getId(), original.toString(), null, null, null));
        others.put(source.getId(), overrides);
        Schedule candidate = occurrenceOn(source, date, start, end);
        return findConflict(candidate, schedules, others);
    }

    static Schedule occurrenceOn(Schedule source, LocalDate date, int start, int end) {
        return new Schedule(0, source.getSubjectId(), date.getDayOfWeek().getValue(),
                start, end, date.toString(), date.toString(), source.getTimeZoneId(),
                null, null, source.getRemindBeforeMinutes());
    }

    public static String formatMinute(int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }

    public static class Conflict {
        public final Schedule schedule;
        public final LocalDate date;
        public final int startMinute;
        public final int endMinute;

        Conflict(Schedule schedule, LocalDate date, int start, int end) {
            this.schedule = schedule;
            this.date = date;
            this.startMinute = start;
            this.endMinute = end;
        }
    }

    private static Instant instant(LocalDate date, int minute, ZoneId zone) {
        return date.atStartOfDay().plusMinutes(minute).atZone(zone).toInstant();
    }

    private static boolean overlaps(Instant start, Instant end, LocalDate otherDate,
                                    int otherStart, int otherEnd, ZoneId otherZone) {
        Instant otherStartsAt = instant(otherDate, otherStart, otherZone);
        Instant otherEndsAt = instant(otherDate, otherEnd, otherZone);
        return start.isBefore(end) && otherStartsAt.isBefore(otherEndsAt)
                && start.isBefore(otherEndsAt) && end.isAfter(otherStartsAt);
    }

    /** Kiểm tra cả ngoại lệ của chuỗi được khôi phục, không tính lại buổi đã hủy/dời. */
    public static Conflict findRestoreConflict(Schedule restoring, List<Schedule> schedules,
                                               Map<Long, List<ScheduleException>> exceptions) {
        List<ScheduleException> overrides = exceptions.getOrDefault(
                restoring.getId(), Collections.emptyList());
        if (overrides.isEmpty()) {
            return findConflict(restoring, schedules, exceptions);
        }
        validate(restoring);
        LocalDate first = LocalDate.parse(restoring.getValidFrom());
        LocalDate last = LocalDate.parse(restoring.getValidTo());
        for (LocalDate day = firstOccurrence(restoring); !day.isAfter(last); day = day.plusWeeks(1)) {
            boolean replaced = false;
            for (ScheduleException override : overrides) {
                if (override.originalDate.equals(day.toString())) {
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                Conflict conflict = findOccurrenceConflict(restoring, day, day,
                        restoring.getStartMinute(), restoring.getEndMinute(), schedules, exceptions);
                if (conflict != null) {
                    return conflict;
                }
            }
        }
        for (ScheduleException override : overrides) {
            LocalDate original = LocalDate.parse(override.originalDate);
            if (override.newDate == null || original.isBefore(first) || original.isAfter(last)
                    || original.getDayOfWeek().getValue() != restoring.getDayOfWeek()) {
                continue;
            }
            Conflict conflict = findOccurrenceConflict(restoring, original, LocalDate.parse(override.newDate),
                    override.startMinute, override.endMinute, schedules, exceptions);
            if (conflict != null) {
                return conflict;
            }
        }
        return null;
    }

    /** So sánh những lần xuất hiện thật, có tính múi giờ và ngoại lệ đang có. */
    public static Conflict findConflict(Schedule candidate, List<Schedule> schedules,
                                        Map<Long, List<ScheduleException>> exceptions) {
        validate(candidate);
        ZoneId zone = ZoneId.of(candidate.getTimeZoneId());
        LocalDate last = LocalDate.parse(candidate.getValidTo());
        for (LocalDate date = firstOccurrence(candidate); !date.isAfter(last); date = date.plusWeeks(1)) {
            Instant start = instant(date, candidate.getStartMinute(), zone);
            Instant end = instant(date, candidate.getEndMinute(), zone);
            for (Schedule other : schedules) {
                if (other.getId() == candidate.getId() && candidate.getId() > 0) {
                    continue;
                }
                Conflict conflict = findOverlappingOccurrence(start, end, other,
                        exceptions.getOrDefault(other.getId(), Collections.emptyList()));
                if (conflict != null) return conflict;
            }
        }
        return null;
    }

    /** Tìm buổi thực tế đè lên một khoảng giờ tuyệt đối, kể cả lịch thi qua nửa đêm. */
    static Conflict findOverlappingOccurrence(Instant start, Instant end, Schedule schedule,
                                              List<ScheduleException> overrides) {
        ZoneId zone = ZoneId.of(schedule.getTimeZoneId());
        LocalDate from = start.atZone(zone).toLocalDate().minusDays(1);
        LocalDate to = end.atZone(zone).toLocalDate();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (!isOriginalDate(schedule, day)) continue;
            String originalDate = day.toString();
            boolean replaced = false;
            for (ScheduleException override : overrides) {
                if (override.originalDate.equals(originalDate)) {
                    replaced = true;
                    break;
                }
            }
            if (!replaced && overlaps(start, end, day, schedule.getStartMinute(),
                    schedule.getEndMinute(), zone)) {
                return new Conflict(schedule, day, schedule.getStartMinute(), schedule.getEndMinute());
            }
        }
        // Một buổi dời có thể nằm ngoài khoảng áp dụng của chuỗi gốc.
        for (ScheduleException override : overrides) {
            if (override.newDate == null
                    || !isOriginalDate(schedule, LocalDate.parse(override.originalDate))) continue;
            LocalDate newDate = LocalDate.parse(override.newDate);
            if (overlaps(start, end, newDate, override.startMinute, override.endMinute, zone)) {
                return new Conflict(schedule, newDate, override.startMinute, override.endMinute);
            }
        }
        return null;
    }
}
