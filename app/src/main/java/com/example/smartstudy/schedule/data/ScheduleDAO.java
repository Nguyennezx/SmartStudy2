package com.example.smartstudy.schedule.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.schedule.reminder.ReminderCoordinator;
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.data.SubjectDAO;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** SQL đặt trong DAO theo chương 6; mọi lời gọi thực hiện trên luồng nền. */
public class ScheduleDAO {
    private final DatabaseHelper helper;
    private final Context appContext;
    private static final String SELECT = "SELECT s.*, sub.name AS subject_name, "
            + "sub.color_hex, sub.teacher_name FROM schedules s JOIN subjects sub ON sub.id=s.subject_id ";

    public ScheduleDAO(Context context) {
        helper = DatabaseHelper.getInstance(context);
        appContext = context.getApplicationContext();
    }

    /** Dùng cùng Helper/transaction khi SubjectDAO kiểm tra khôi phục môn. */
    public ScheduleDAO(DatabaseHelper helper) {
        this.helper = helper;
        appContext = null;
    }

    public List<Schedule> getAll() {
        return read(SELECT + "WHERE s.is_archived=0 AND sub.is_archived=0 "
                + "ORDER BY s.day_of_week, s.start_minute, s.id", null);
    }

    public Schedule getById(long id) {
        List<Schedule> schedules = read(SELECT + "WHERE s.id=? AND s.is_archived=0",
                new String[]{String.valueOf(id)});
        return schedules.isEmpty() ? null : schedules.get(0);
    }

    /** Gọi trong transaction khôi phục môn, trước khi đổi is_archived. */
    public void validateSubjectRestore(long subjectId) {
        if (!helper.getWritableDatabase().inTransaction()) {
            throw new IllegalStateException("Kiểm tra khôi phục phải nằm trong transaction.");
        }
        List<Schedule> restoring = read(SELECT + "WHERE s.subject_id=? AND s.is_archived=0",
                new String[]{String.valueOf(subjectId)});
        List<Schedule> visibleAfterRestore = getAll();
        visibleAfterRestore.addAll(restoring);
        Map<Long, List<ScheduleException>> exceptions = getExceptions();
        List<Exam> exams = new ExamDAO(helper).getAll();
        for (Schedule schedule : restoring) {
            ScheduleRules.Conflict conflict = ScheduleRules.findRestoreConflict(
                    schedule, visibleAfterRestore, exceptions);
            if (conflict != null) {
                String date = conflict.date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                throw new IllegalArgumentException("Lịch của môn này trùng với "
                        + conflict.schedule.getSubjectName() + " ngày " + date + ", "
                        + ScheduleRules.formatMinute(conflict.startMinute) + "–"
                        + ScheduleRules.formatMinute(conflict.endMinute) + " ("
                        + conflict.schedule.getTimeZoneId() + ").\n\n"
                        + "Môn vẫn được lưu trữ. Vui lòng điều chỉnh lịch bị trùng rồi khôi phục lại.");
            }
            // Lịch thi của chính môn đang khôi phục cũng sẽ hiện lại cùng lịch học.
            checkExamConflicts(schedule, exceptions.getOrDefault(schedule.getId(), Collections.emptyList()),
                    exams, subjectId);
        }
    }

    /** Kiểm tra lịch thi với các buổi học đang hoạt động trong transaction của ExamDAO. */
    public void validateExamAgainstClasses(Exam exam) {
        Map<Long, List<ScheduleException>> exceptions = getExceptions();
        for (Schedule schedule : getAll()) {
            ScheduleRules.Conflict conflict = findExamOverlap(exam, schedule,
                    exceptions.getOrDefault(schedule.getId(), Collections.emptyList()));
            if (conflict != null) {
                throw new IllegalArgumentException("Trùng lịch học môn " + schedule.getSubjectName()
                        + " ngày " + formatDate(conflict.date) + ", "
                        + ScheduleRules.formatMinute(conflict.startMinute) + "–"
                        + ScheduleRules.formatMinute(conflict.endMinute)
                        + " (" + schedule.getTimeZoneId() + ").");
            }
        }
    }

    private static void checkExamConflicts(Schedule schedule, List<ScheduleException> exceptions,
                                           List<Exam> exams, long restoringSubjectId) {
        for (Exam exam : exams) {
            if (exam.cancelled || (exam.subjectArchived && exam.subjectId != restoringSubjectId)) continue;
            ScheduleRules.Conflict conflict = findExamOverlap(exam, schedule, exceptions);
            if (conflict != null) {
                throw new IllegalArgumentException("Buổi học ngày " + formatDate(conflict.date)
                        + " trùng lịch thi môn " + exam.subjectName + " (" + exam.title + ").");
            }
        }
    }

    private static ScheduleRules.Conflict findExamOverlap(Exam exam, Schedule schedule,
                                                           List<ScheduleException> exceptions) {
        return ScheduleRules.findOverlappingOccurrence(Instant.ofEpochMilli(exam.startsAt),
                Instant.ofEpochMilli(exam.endsAt()), schedule, exceptions);
    }

    private static String formatDate(LocalDate date) {
        return date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    public String getDefaultTimeZone() {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                "SELECT time_zone_id FROM app_settings WHERE id=1", null)) {
            if (!cursor.moveToFirst()) {
                throw new IllegalStateException("Thiếu cài đặt múi giờ.");
            }
            return cursor.getString(0);
        }
    }

    public static class CalendarData {
        public final List<Schedule> schedules;
        public final Map<Long, List<ScheduleException>> exceptions;
        public final String timeZoneId;
        public final boolean remindersEnabled;

        CalendarData(List<Schedule> schedules, Map<Long, List<ScheduleException>> exceptions,
                     String timeZoneId, boolean remindersEnabled) {
            this.schedules = schedules;
            this.exceptions = exceptions;
            this.timeZoneId = timeZoneId;
            this.remindersEnabled = remindersEnabled;
        }
    }

    /** Đọc lịch, ngoại lệ và múi giờ trong cùng một snapshot SQLite. */
    public CalendarData getCalendarData() {
        SQLiteDatabase db = helper.getReadableDatabase();
        db.beginTransactionNonExclusive();
        try {
            boolean enabled;
            try (Cursor cursor = db.rawQuery("SELECT reminders_enabled FROM app_settings WHERE id=1", null)) {
                if (!cursor.moveToFirst()) {
                    throw new IllegalStateException("Thiếu cài đặt nhắc lịch.");
                }
                enabled = cursor.getInt(0) == 1;
            }
            CalendarData data = new CalendarData(getAll(), getExceptions(), getDefaultTimeZone(), enabled);
            db.setTransactionSuccessful();
            return data;
        } finally {
            db.endTransaction();
        }
    }

    private List<Schedule> read(String sql, String[] args) {
        List<Schedule> schedules = new ArrayList<>();
        try (Cursor c = helper.getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                int reminderIndex = c.getColumnIndexOrThrow("remind_before_minutes");
                Schedule schedule = new Schedule(
                        c.getLong(c.getColumnIndexOrThrow("id")),
                        c.getLong(c.getColumnIndexOrThrow("subject_id")),
                        c.getInt(c.getColumnIndexOrThrow("day_of_week")),
                        c.getInt(c.getColumnIndexOrThrow("start_minute")),
                        c.getInt(c.getColumnIndexOrThrow("end_minute")),
                        c.getString(c.getColumnIndexOrThrow("valid_from")),
                        c.getString(c.getColumnIndexOrThrow("valid_to")),
                        c.getString(c.getColumnIndexOrThrow("time_zone_id")),
                        c.getString(c.getColumnIndexOrThrow("room")),
                        c.getString(c.getColumnIndexOrThrow("note")),
                        c.isNull(reminderIndex) ? null : c.getInt(reminderIndex));
                schedule.setSubjectDisplay(c.getString(c.getColumnIndexOrThrow("subject_name")),
                        c.getString(c.getColumnIndexOrThrow("color_hex")),
                        c.getString(c.getColumnIndexOrThrow("teacher_name")));
                schedules.add(schedule);
            }
        }
        return schedules;
    }

    public long save(Schedule schedule) {
        return save(schedule, null);
    }

    /** Môn nháp chỉ được tạo khi lịch cũng lưu thành công. */
    public long save(Schedule schedule, Subject newSubject) {
        SQLiteDatabase db = helper.getWritableDatabase();
        long id = schedule.getId();
        db.beginTransaction();
        try {
            if (newSubject != null) {
                if (id != 0 || schedule.getSubjectId() != -1) {
                    throw new IllegalArgumentException("Chỉ tạo kèm môn mới khi thêm lịch.");
                }
                long subjectId = new SubjectDAO(helper).insert(newSubject.getName(),
                        newSubject.getTeacherName(), newSubject.getColorHex(), newSubject.getSemesterId());
                schedule = new Schedule(id, subjectId, schedule.getDayOfWeek(),
                        schedule.getStartMinute(), schedule.getEndMinute(), schedule.getValidFrom(),
                        schedule.getValidTo(), schedule.getTimeZoneId(), schedule.getRoom(),
                        schedule.getNote(), schedule.getRemindBeforeMinutes());
            }
            ScheduleRules.validate(schedule);
            try (Cursor c = db.rawQuery("SELECT id FROM subjects WHERE id=? AND is_archived=0",
                    new String[]{String.valueOf(schedule.getSubjectId())})) {
                if (!c.moveToFirst()) {
                    throw new IllegalArgumentException("Môn đã lưu trữ hoặc không còn tồn tại. Vui lòng chọn lại.");
                }
            }
            long created = System.currentTimeMillis();
            if (schedule.getId() > 0) {
                Schedule old = getById(schedule.getId());
                if (old == null) {
                    throw new IllegalArgumentException("Lịch học không còn tồn tại.");
                }
                try (Cursor c = db.rawQuery("SELECT 1 FROM schedule_exceptions WHERE schedule_id=? LIMIT 1",
                        new String[]{String.valueOf(schedule.getId())})) {
                    if (c.moveToFirst()) {
                        throw new IllegalArgumentException("Lịch có buổi đã đổi hoặc hủy. Khôi phục các buổi về lịch gốc trước khi sửa cả chuỗi.");
                    }
                }
                try (Cursor c = db.rawQuery("SELECT created_at_ms FROM schedules WHERE id=?",
                        new String[]{String.valueOf(schedule.getId())})) {
                    c.moveToFirst();
                    created = c.getLong(0);
                }
            }
            ScheduleRules.Conflict conflict = ScheduleRules.findConflict(schedule, getAll(), getExceptions());
            if (conflict != null) {
                String date = conflict.date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                throw new IllegalArgumentException("Trùng môn " + conflict.schedule.getSubjectName()
                        + " ngày " + date + ", " + ScheduleRules.formatMinute(conflict.startMinute)
                        + "–" + ScheduleRules.formatMinute(conflict.endMinute)
                        + " (" + conflict.schedule.getTimeZoneId() + ").");
            }
            checkExamConflicts(schedule, Collections.emptyList(), new ExamDAO(helper).getAll(), 0);
            ContentValues values = new ContentValues();
            values.put("subject_id", schedule.getSubjectId());
            values.put("day_of_week", schedule.getDayOfWeek());
            values.put("start_minute", schedule.getStartMinute());
            values.put("end_minute", schedule.getEndMinute());
            values.put("valid_from", schedule.getValidFrom());
            values.put("valid_to", schedule.getValidTo());
            values.put("time_zone_id", schedule.getTimeZoneId());
            values.put("room", schedule.getRoom() == null ? null : schedule.getRoom().trim());
            values.put("note", schedule.getNote() == null ? null : schedule.getNote().trim());
            if (schedule.getRemindBeforeMinutes() == null) {
                values.putNull("remind_before_minutes");
            } else {
                values.put("remind_before_minutes", schedule.getRemindBeforeMinutes());
            }
            values.put("updated_at_ms", Math.max(created, System.currentTimeMillis()));
            if (id <= 0) {
                values.put("created_at_ms", created);
                id = db.insertOrThrow("schedules", null, values);
            } else {
                int changed = db.update("schedules", values, "id=?", new String[]{String.valueOf(id)});
                if (changed != 1) {
                    throw new IllegalStateException("Không cập nhật được lịch học.");
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        if (appContext != null) {
            ReminderCoordinator.scheduleChanged(appContext, id);
        }
        return id;
    }

    public void saveOccurrence(ScheduleException change, boolean restore) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            List<Schedule> schedules = getAll();
            Schedule source = null;
            for (Schedule item : schedules) {
                if (item.getId() == change.scheduleId) source = item;
            }
            if (source == null) throw new IllegalArgumentException("Lịch đã bị xóa hoặc môn đã lưu trữ.");
            LocalDate original = parseOccurrenceDate(change.originalDate);
            if (!ScheduleRules.isOriginalDate(source, original)) {
                throw new IllegalArgumentException("Ngày gốc không còn thuộc lịch lặp.");
            }
            if (restore || change.newDate != null) {
                if (!restore && (change.startMinute == null || change.endMinute == null)) {
                    throw new IllegalArgumentException("Vui lòng chọn đủ giờ bắt đầu và kết thúc.");
                }
                LocalDate date = restore ? original : parseOccurrenceDate(change.newDate);
                int start = restore ? source.getStartMinute() : change.startMinute;
                int end = restore ? source.getEndMinute() : change.endMinute;
                ScheduleRules.Conflict conflict = ScheduleRules.findOccurrenceConflict(
                        source, original, date, start, end, schedules, getExceptions());
                if (conflict != null) {
                    throw new IllegalArgumentException("Trùng với " + conflict.schedule.getSubjectName()
                            + " ngày " + conflict.date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                            + " lúc " + ScheduleRules.formatMinute(conflict.startMinute) + ".");
                }
                Schedule occurrence = ScheduleRules.occurrenceOn(source, date, start, end);
                checkExamConflicts(occurrence, Collections.emptyList(), new ExamDAO(helper).getAll(), 0);
            }
            String[] args = {String.valueOf(change.scheduleId), original.toString()};
            String where = "schedule_id=? AND original_date=?";
            if (restore) {
                db.delete("schedule_exceptions", where, args);
            } else {
                ContentValues values = new ContentValues();
                values.put("action", change.newDate == null ? "cancelled" : "rescheduled");
                values.put("new_date", change.newDate);
                values.put("new_start_minute", change.startMinute);
                values.put("new_end_minute", change.endMinute);
                values.put("new_room", change.newRoom == null ? null : change.newRoom.trim());
                long now = System.currentTimeMillis();
                try (Cursor cursor = db.query("schedule_exceptions", new String[]{"created_at_ms"},
                        where, args, null, null, null)) {
                    if (cursor.moveToFirst()) now = Math.max(now, cursor.getLong(0));
                }
                values.put("updated_at_ms", now);
                if (db.update("schedule_exceptions", values, where, args) == 0) {
                    values.put("schedule_id", change.scheduleId);
                    values.put("original_date", original.toString());
                    values.put("created_at_ms", now);
                    db.insertOrThrow("schedule_exceptions", null, values);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        if (appContext != null) ReminderCoordinator.scheduleChanged(appContext, change.scheduleId);
    }

    private static LocalDate parseOccurrenceDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException | NullPointerException error) {
            throw new IllegalArgumentException("Ngày buổi học không hợp lệ.");
        }
    }

    private Map<Long, List<ScheduleException>> getExceptions() {
        Map<Long, List<ScheduleException>> result = new HashMap<>();
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT schedule_id, original_date, new_date, new_start_minute, new_end_minute, new_room "
                        + "FROM schedule_exceptions", null)) {
            while (c.moveToNext()) {
                long id = c.getLong(0);
                List<ScheduleException> items = result.get(id);
                if (items == null) {
                    items = new ArrayList<>();
                    result.put(id, items);
                }
                items.add(new ScheduleException(id, c.getString(1), c.getString(2),
                        c.isNull(3) ? null : c.getInt(3), c.isNull(4) ? null : c.getInt(4),
                        c.getString(5)));
            }
        }
        return result;
    }

    public boolean delete(long id) {
        boolean deleted = helper.getWritableDatabase().delete("schedules", "id=?",
                new String[]{String.valueOf(id)}) == 1;
        if (deleted && appContext != null) {
            ReminderCoordinator.scheduleChanged(appContext, id);
        }
        return deleted;
    }
}
