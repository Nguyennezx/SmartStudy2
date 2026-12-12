package com.example.smartstudy.exam.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import com.example.smartstudy.schedule.reminder.ReminderCoordinator;
import java.util.ArrayList;
import java.util.List;

/** C6: model/DAO, Cursor, ContentValues và transaction trên Helper chung. */
public final class ExamDAO {
    private final DatabaseHelper helper;
    private final Context appContext;

    public ExamDAO(Context context) {
        helper = DatabaseHelper.getInstance(context);
        appContext = context.getApplicationContext();
    }

    public ExamDAO(DatabaseHelper helper) {
        this.helper = helper;
        appContext = null;
    }

    public String timeZone() { return new ScheduleDAO(helper).getDefaultTimeZone(); }

    public List<Exam> getAll() {
        List<Exam> result = new ArrayList<>();
        String sql = "SELECT e.*,s.name AS subject_name,s.color_hex,s.is_archived AS subject_archived,"
                + "sem.id AS semester_id,sem.name AS semester_name FROM exams e JOIN subjects s ON s.id=e.subject_id "
                + "LEFT JOIN semesters sem ON sem.id=s.semester_id ORDER BY e.starts_at_ms,e.id";
        try (Cursor c = helper.getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                int reminder = c.getColumnIndexOrThrow("remind_before_minutes");
                Exam exam = new Exam(c.getLong(c.getColumnIndexOrThrow("id")),
                        c.getLong(c.getColumnIndexOrThrow("subject_id")),
                        c.getString(c.getColumnIndexOrThrow("title")),
                        c.getLong(c.getColumnIndexOrThrow("starts_at_ms")),
                        c.getInt(c.getColumnIndexOrThrow("duration_minutes")),
                        c.getString(c.getColumnIndexOrThrow("location")),
                        c.getString(c.getColumnIndexOrThrow("note")),
                        c.isNull(reminder) ? null : c.getInt(reminder),
                        c.getInt(c.getColumnIndexOrThrow("is_cancelled")) == 1);
                exam.subjectName = c.getString(c.getColumnIndexOrThrow("subject_name"));
                exam.colorHex = c.getString(c.getColumnIndexOrThrow("color_hex"));
                int semester = c.getColumnIndexOrThrow("semester_id");
                exam.semesterId = c.isNull(semester) ? null : c.getLong(semester);
                exam.semesterName = c.getString(c.getColumnIndexOrThrow("semester_name"));
                exam.subjectArchived = c.getInt(c.getColumnIndexOrThrow("subject_archived")) == 1;
                result.add(exam);
            }
        }
        return result;
    }

    public Exam getById(long id) {
        for (Exam exam : getAll()) {
            if (exam.id == id) return exam;
        }
        return null;
    }

    private void checkActiveSubject(SQLiteDatabase db, long subjectId) {
        try (Cursor c = db.rawQuery("SELECT id FROM subjects WHERE id=? AND is_archived=0",
                new String[]{String.valueOf(subjectId)})) {
            if (!c.moveToFirst()) throw new IllegalArgumentException("Môn đã lưu trữ hoặc không còn tồn tại. Hãy chọn lại môn.");
        }
    }

    private void checkConflict(Exam candidate) {
        for (Exam other : getAll()) {
            if (other.id != candidate.id && ExamRules.overlaps(candidate, other)) {
                throw new IllegalArgumentException("Trùng giờ thi với môn " + other.subjectName + ". Vui lòng kiểm tra lại.");
            }
        }
        new ScheduleDAO(helper).validateExamAgainstClasses(candidate);
    }

    public long save(Exam exam) {
        ExamRules.validate(exam);
        SQLiteDatabase db = helper.getWritableDatabase();
        long id = exam.id;
        db.beginTransaction();
        try {
            checkActiveSubject(db, exam.subjectId);
            Exam existing = id > 0 ? getById(id) : null;
            if (id > 0 && existing == null) throw new IllegalArgumentException("Lịch thi không còn tồn tại.");
            // Trạng thái hủy lấy từ DB hiện tại, tránh form cũ ghi đè thao tác hủy.
            boolean cancelled = existing != null && existing.cancelled;
            Exam candidate = new Exam(id, exam.subjectId, exam.title, exam.startsAt,
                    exam.durationMinutes, exam.location, exam.note, exam.reminderMinutes, cancelled);
            if (!cancelled) checkConflict(candidate);
            long now = System.currentTimeMillis();
            if (id > 0) {
                try (Cursor c = db.rawQuery("SELECT created_at_ms FROM exams WHERE id=?",
                        new String[]{String.valueOf(id)})) {
                    if (c.moveToFirst()) now = Math.max(now, c.getLong(0));
                }
            }
            ContentValues values = new ContentValues();
            values.put("subject_id", exam.subjectId);
            values.put("title", exam.title.trim());
            values.put("starts_at_ms", exam.startsAt);
            values.put("duration_minutes", exam.durationMinutes);
            values.put("location", exam.location == null ? null : exam.location.trim());
            values.put("note", exam.note == null ? null : exam.note.trim());
            if (exam.reminderMinutes == null) values.putNull("remind_before_minutes");
            else values.put("remind_before_minutes", exam.reminderMinutes);
            values.put("updated_at_ms", now);
            if (id == 0) {
                values.put("created_at_ms", now);
                id = db.insertOrThrow("exams", null, values);
            } else if (db.update("exams", values, "id=?", new String[]{String.valueOf(id)}) != 1) {
                throw new IllegalArgumentException("Lịch thi không còn tồn tại.");
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        refresh();
        return id;
    }

    public void setCancelled(long id, boolean cancelled) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            Exam exam = getById(id);
            if (exam == null) throw new IllegalArgumentException("Lịch thi không còn tồn tại.");
            if (!cancelled) {
                checkActiveSubject(db, exam.subjectId);
                Exam restored = new Exam(exam.id, exam.subjectId, exam.title, exam.startsAt,
                        exam.durationMinutes, exam.location, exam.note, exam.reminderMinutes, false);
                checkConflict(restored);
            }
            db.execSQL("UPDATE exams SET is_cancelled=?,updated_at_ms=MAX(created_at_ms,?) WHERE id=?",
                    new Object[]{cancelled ? 1 : 0, System.currentTimeMillis(), id});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        refresh();
    }

    /** Khôi phục môn cũng phải kiểm tra các lịch thi sẽ xuất hiện trở lại. */
    public void validateSubjectRestore(long subjectId) {
        if (!helper.getWritableDatabase().inTransaction()) {
            throw new IllegalStateException("Kiểm tra khôi phục môn phải nằm trong transaction.");
        }
        List<Exam> visible = getAll();
        for (Exam exam : visible) {
            if (exam.subjectId == subjectId) exam.subjectArchived = false;
        }
        for (Exam restored : visible) {
            if (restored.subjectId != subjectId || restored.cancelled) continue;
            for (Exam other : visible) {
                if (other.id != restored.id && ExamRules.overlaps(restored, other)) {
                    throw new IllegalArgumentException("Lịch thi của môn này trùng với " + other.subjectName
                            + ". Hãy điều chỉnh lịch thi trước khi khôi phục môn.");
                }
            }
            new ScheduleDAO(helper).validateExamAgainstClasses(restored);
        }
    }

    public void delete(long id) {
        if (helper.getWritableDatabase().delete("exams", "id=?", new String[]{String.valueOf(id)}) != 1) {
            throw new IllegalArgumentException("Lịch thi không còn tồn tại.");
        }
        refresh();
    }

    private void refresh() {
        if (appContext != null) ReminderCoordinator.refresh(appContext);
    }
}
