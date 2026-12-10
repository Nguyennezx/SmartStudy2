package com.example.smartstudy.assignment.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.assignment.data.AssignmentDAO;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel xử lý lưu hoặc xóa bài tập trên luồng nền cho AssignmentEditActivity. */
public final class AssignmentEditViewModel extends AndroidViewModel {
    public static final class ActionResult {
        public final boolean success;
        public final boolean deleted;
        public final String error;

        private ActionResult(boolean success, boolean deleted, String error) {
            this.success = success;
            this.deleted = deleted;
            this.error = error;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final MutableLiveData<ActionResult> result = new MutableLiveData<>();
    private volatile boolean busy;

    public AssignmentEditViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<ActionResult> result() {
        return result;
    }

    public boolean isBusy() {
        return busy;
    }

    public void clearResult() {
        result.setValue(null);
    }

    public void save(
            long id,
            long subjectId,
            String title,
            String description,
            Long dueAtMs,
            String priority,
            String status,
            Integer remindBeforeMinutes) {
        if (busy) {
            return;
        }
        busy = true;
        executor.execute(() -> {
            try {
                AssignmentDAO dao = new AssignmentDAO(getApplication());
                if (id > 0) {
                    dao.update(id, subjectId, title, description, dueAtMs, priority, status, remindBeforeMinutes);
                } else {
                    dao.insert(subjectId, title, description, dueAtMs, priority, status, remindBeforeMinutes);
                }
                busy = false;
                result.postValue(new ActionResult(true, false, ""));
            } catch (Exception failure) {
                busy = false;
                String msg = failure.getMessage();
                result.postValue(new ActionResult(false, false,
                        msg == null || msg.trim().isEmpty() ? "Không lưu được bài tập." : msg));
            }
        });
    }

    public void delete(long id) {
        if (busy || id <= 0) {
            return;
        }
        busy = true;
        executor.execute(() -> {
            try {
                new AssignmentDAO(getApplication()).delete(id);
                busy = false;
                result.postValue(new ActionResult(true, true, ""));
            } catch (Exception failure) {
                busy = false;
                String msg = failure.getMessage();
                result.postValue(new ActionResult(false, false,
                        msg == null || msg.trim().isEmpty() ? "Không xóa được bài tập." : msg));
            }
        });
    }

    @Override
    protected void onCleared() {
        executor.shutdown();
        super.onCleared();
    }
}
