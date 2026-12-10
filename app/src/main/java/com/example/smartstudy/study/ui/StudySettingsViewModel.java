package com.example.smartstudy.study.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.study.data.StudySettings;
import com.example.smartstudy.study.data.StudySettingsDAO;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel tải và lưu cài đặt thời lượng Pomodoro / mục tiêu ngày vào app_settings. */
public final class StudySettingsViewModel extends AndroidViewModel {
    public static final class SaveResult {
        public final boolean success;
        public final String error;

        SaveResult(boolean success, String error) {
            this.success = success;
            this.error = error;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final MutableLiveData<StudySettings> settings = new MutableLiveData<>();
    private final MutableLiveData<SaveResult> saveResult = new MutableLiveData<>();
    private volatile boolean saving;

    public StudySettingsViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<StudySettings> settings() {
        return settings;
    }

    public LiveData<SaveResult> saveResult() {
        return saveResult;
    }

    public boolean isSaving() {
        return saving;
    }

    public void load() {
        executor.execute(() -> {
            StudySettings loaded = new StudySettingsDAO(getApplication()).getSettings();
            settings.postValue(loaded);
        });
    }

    public void save(
            int focusMinutes,
            int shortBreakMinutes,
            int longBreakMinutes,
            int cyclesBeforeLongBreak,
            int dailyGoalMinutes) {
        if (saving) {
            return;
        }
        saving = true;
        executor.execute(() -> {
            try {
                new StudySettingsDAO(getApplication()).saveStudySettings(
                        focusMinutes,
                        shortBreakMinutes,
                        longBreakMinutes,
                        cyclesBeforeLongBreak,
                        dailyGoalMinutes);
                saving = false;
                saveResult.postValue(new SaveResult(true, ""));
            } catch (Exception failure) {
                saving = false;
                String msg = failure.getMessage();
                saveResult.postValue(new SaveResult(false,
                        msg == null || msg.trim().isEmpty()
                                ? "Không lưu được cài đặt học tập."
                                : msg));
            }
        });
    }

    public void clearSaveResult() {
        saveResult.setValue(null);
    }

    @Override
    protected void onCleared() {
        executor.shutdown();
    }
}
