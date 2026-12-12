package com.example.smartstudy.exam.ui;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.subject.data.Semester;
import com.example.smartstudy.subject.data.SemesterDAO;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Giữ tác vụ đọc/ghi khi xoay màn hình, mọi SQL chạy ở luồng nền. */
public final class ExamViewModel extends AndroidViewModel {
    public static final class State {
        public final List<Exam> exams;
        public final List<Semester> semesters;
        public final ZoneId zone;
        public final boolean busy;
        public final boolean loaded;
        public final String error;
        State(List<Exam> exams, List<Semester> semesters, ZoneId zone, boolean busy, boolean loaded, String error) {
            this.exams = exams;
            this.semesters = semesters;
            this.zone = zone;
            this.busy = busy;
            this.loaded = loaded;
            this.error = error;
        }
    }
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(
            Collections.emptyList(), Collections.emptyList(), ZoneId.of("Asia/Ho_Chi_Minh"), false, false, ""));
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean cleared;

    public ExamViewModel(Application app) { super(app); }
    public LiveData<State> state() { return state; }
    public void reload() { execute(dao -> { }); }
    public void cancel(long id, boolean cancelled) { execute(dao -> dao.setCancelled(id, cancelled)); }
    public void delete(long id) { execute(dao -> dao.delete(id)); }
    private interface Operation { void run(ExamDAO dao); }

    private void execute(Operation operation) {
        State previous = state.getValue();
        if (cleared || previous.busy) return;
        state.setValue(new State(previous.exams, previous.semesters, previous.zone, true, previous.loaded, ""));
        executor.execute(() -> {
            State result;
            try {
                ExamDAO dao = new ExamDAO(getApplication());
                operation.run(dao);
                List<Semester> semesters = new SemesterDAO(getApplication()).getAll();
                result = new State(dao.getAll(), semesters, ZoneId.of(dao.timeZone()), false, true, "");
            } catch (Exception failure) {
                String error = failure instanceof IllegalArgumentException ? failure.getMessage()
                        : "Chưa tải hoặc cập nhật được lịch thi. Vui lòng thử lại.";
                android.util.Log.e("Exam", "Không xử lý được lịch thi", failure);
                result = new State(previous.exams, previous.semesters, previous.zone, false, previous.loaded, error);
            }
            State completed = result;
            main.post(() -> { if (!cleared) state.setValue(completed); });
        });
    }
    @Override protected void onCleared() { cleared = true; executor.shutdown(); }
}
