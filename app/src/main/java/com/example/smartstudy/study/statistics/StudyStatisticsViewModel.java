package com.example.smartstudy.study.statistics;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel tải bất đồng bộ dữ liệu thống kê bài tập và phiên học. */
public final class StudyStatisticsViewModel extends AndroidViewModel {
    public static final class UiState {
        public final boolean loading;
        public final int rangeMode;
        public final String error;
        public final StudyStatisticsSnapshot snapshot;

        UiState(boolean loading, int rangeMode, String error, StudyStatisticsSnapshot snapshot) {
            this.loading = loading;
            this.rangeMode = rangeMode;
            this.error = error;
            this.snapshot = snapshot;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final MutableLiveData<UiState> state = new MutableLiveData<>();

    private int rangeMode = StudyStatisticsRules.RANGE_WEEK;
    private StudyStatisticsSnapshot lastSnapshot;

    public StudyStatisticsViewModel(@NonNull Application application) {
        super(application);
        state.setValue(new UiState(true, rangeMode, "", null));
        reload();
    }

    public LiveData<UiState> state() {
        return state;
    }

    public void setRangeMode(int mode) {
        if (rangeMode == mode) {
            return;
        }
        rangeMode = mode;
        reload();
    }

    public void reload() {
        final int targetMode = rangeMode;
        state.postValue(new UiState(true, targetMode, "", lastSnapshot));
        executor.execute(() -> {
            try {
                StudyStatisticsSnapshot loaded = new StudyStatisticsDAO(getApplication())
                        .loadSnapshot(targetMode, System.currentTimeMillis());
                if (targetMode == rangeMode) {
                    lastSnapshot = loaded;
                }
                state.postValue(new UiState(false, targetMode, "", loaded));
            } catch (Exception failure) {
                state.postValue(new UiState(
                        false,
                        targetMode,
                        failure.getMessage() == null
                                ? "Chưa tải được dữ liệu thống kê."
                                : failure.getMessage(),
                        lastSnapshot));
            }
        });
    }

    @Override
    protected void onCleared() {
        executor.shutdown();
        super.onCleared();
    }
}
