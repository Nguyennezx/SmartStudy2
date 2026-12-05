package com.example.smartstudy.exam.ui;

import android.app.Application;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ExamEditViewModel extends AndroidViewModel {
    private final MutableLiveData<String> result = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean saving;
    public ExamEditViewModel(Application app) { super(app); }
    public LiveData<String> result() { return result; }
    public boolean isSaving() { return saving; }
    public void save(Exam exam) {
        if (saving) return;
        saving = true;
        executor.execute(() -> {
            try {
                new ExamDAO(getApplication()).save(exam);
                result.postValue("");
            } catch (Exception failure) {
                android.util.Log.e("Exam", "Không lưu được lịch thi", failure);
                result.postValue(failure instanceof IllegalArgumentException ? failure.getMessage()
                        : "Chưa lưu được lịch thi. Vui lòng thử lại.");
            }
        });
    }
    public void clearError() { saving = false; result.setValue(null); }
    @Override protected void onCleared() { executor.shutdown(); }
}
