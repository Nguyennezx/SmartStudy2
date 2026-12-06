package com.example.smartstudy.subject.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.schedule.data.Schedule;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import com.example.smartstudy.schedule.data.ScheduleException;
import java.io.File;
import java.time.Instant;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Mỗi test dùng file riêng trong cache, không ghi database của người dùng. */
@RunWith(AndroidJUnit4.class)
public class ExamDAOTest {
    private File file;
    private SQLiteDatabase db;
    private DatabaseHelper helper;
    private ExamDAO dao;
    private final long start = Instant.parse("2026-11-25T01:00:00Z").toEpochMilli();
    @Before public void setup() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        file = File.createTempFile("exam-test-", ".db", context.getCacheDir());
        db = SQLiteDatabase.openOrCreateDatabase(file, null);
        helper = new DatabaseHelper(context) {
            @Override public SQLiteDatabase getReadableDatabase() { return db; }
            @Override public SQLiteDatabase getWritableDatabase() { return db; }
        };
        helper.onConfigure(db);
        helper.onCreate(db);
        db.execSQL("INSERT INTO subjects(id,name,created_at_ms,updated_at_ms) VALUES(1,'Java',1,1),(2,'SQL',1,1)");
        dao = new ExamDAO(helper);
    }
    @After public void cleanup() {
        if (db != null) db.close();
        if (file != null) SQLiteDatabase.deleteDatabase(file);
    }
    private Exam exam(long id, long subject, long when) {
        return new Exam(id, subject, "Thi cuối kỳ", when, 90, "B201", "Mang thẻ", 30, false);
    }
    @Test public void saveEditReopenDeletePreserveSubjects() {
        long id = dao.save(exam(0, 1, start));
        assertEquals(id, dao.save(exam(id, 2, start + 60000)));
        db.close();
        db = SQLiteDatabase.openOrCreateDatabase(file, null);
        helper.onConfigure(db);
        assertEquals(2, dao.getById(id).subjectId);
        assertEquals("SQL", dao.getById(id).subjectName);
        dao.delete(id);
        assertNull(dao.getById(id));
        assertEquals(2, new SubjectDAO(helper).getActiveSubjects().size());
    }
    @Test public void conflictRollsBackAndCancelledDoesNotBlock() {
        long first = dao.save(exam(0, 1, start));
        try { dao.save(exam(0, 2, start + 60000)); fail(); }
        catch (IllegalArgumentException expected) { assertEquals(1, dao.getAll().size()); }
        dao.setCancelled(first, true);
        dao.save(exam(0, 2, start));
        try { dao.setCancelled(first, false); fail(); }
        catch (IllegalArgumentException expected) { assertTrue(dao.getById(first).cancelled); }
    }
    @Test public void restoringSubjectChecksItsExamsInSameTransaction() {
        dao.save(exam(0, 1, start));
        SubjectDAO subjects = new SubjectDAO(helper);
        subjects.setArchived(1, true);
        dao.save(exam(0, 2, start));
        try { subjects.setArchived(1, false); fail(); }
        catch (IllegalArgumentException expected) { assertEquals(1, subjects.getByArchived(true).size()); }
    }
    @Test public void staleFormPreservesCancellationAndArchivedSubjectCannotSave() {
        long id = dao.save(exam(0, 1, start));
        dao.setCancelled(id, true);
        dao.save(exam(id, 1, start + 60000));
        assertTrue(dao.getById(id).cancelled);
        new SubjectDAO(helper).setArchived(1, true);
        try { dao.save(exam(id, 1, start)); fail(); }
        catch (IllegalArgumentException expected) { assertEquals(start + 60000, dao.getById(id).startsAt); }
    }

    @Test public void classAndExamBlockEachOtherButCancelledEventsFreeTheSlot() {
        ScheduleDAO schedules = new ScheduleDAO(helper);
        long classId = schedules.save(wednesday(480));
        try {
            dao.save(exam(0, 2, start));
            fail("A class must block the overlapping exam.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Trùng lịch học môn Java"));
            assertTrue(dao.getAll().isEmpty());
        }

        ScheduleException cancellation = new ScheduleException(classId, "2026-11-25", null, null, null);
        schedules.saveOccurrence(cancellation, false);
        long examId = dao.save(exam(0, 2, start));
        try {
            schedules.save(wednesday(480));
            fail("An exam must block a new class.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("trùng lịch thi môn SQL"));
        }
        try {
            schedules.saveOccurrence(cancellation, true);
            fail("Restoring the cancelled class would collide with the exam.");
        } catch (IllegalArgumentException expected) {
            assertEquals(1, schedules.getCalendarData().exceptions.get(classId).size());
        }

        schedules.save(wednesday(570)); // Buổi học bắt đầu ngay lúc kết thúc thi.
        dao.setCancelled(examId, true);
        schedules.saveOccurrence(cancellation, true);
        try {
            dao.setCancelled(examId, false);
            fail("Restoring the exam would collide with the class.");
        } catch (IllegalArgumentException expected) {
            assertTrue(dao.getById(examId).cancelled);
        }
    }

    @Test public void restoringArchivedSubjectChecksClassAgainstActiveExam() {
        ScheduleDAO schedules = new ScheduleDAO(helper);
        SubjectDAO subjects = new SubjectDAO(helper);
        schedules.save(wednesday(480));
        subjects.setArchived(1, true);
        dao.save(exam(0, 2, start));
        try {
            subjects.setArchived(1, false);
            fail("The restored class would collide with the exam.");
        } catch (IllegalArgumentException expected) {
            assertEquals(1, subjects.getByArchived(true).size());
            assertTrue(schedules.getAll().isEmpty());
        }
    }

    private Schedule wednesday(int minute) {
        return new Schedule(0, 1, 3, minute, minute + 60, "2026-11-25", "2026-11-25",
                "Asia/Ho_Chi_Minh", null, null, null);
    }
}
