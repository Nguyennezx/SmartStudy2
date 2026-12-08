package com.example.smartstudy.statistics;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.device.ble.BleSession;
import com.example.smartstudy.statistics.data.PostureHistoryDAO;
import com.example.smartstudy.statistics.data.PostureSessionRecord;
import com.example.smartstudy.statistics.data.PostureStatsCalculator;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

public class StatisticsViewModel extends AndroidViewModel {
    private final PostureHistoryDAO dao;
    private final MutableLiveData<PostureStatsCalculator.Period> selectedPeriod =
            new MutableLiveData<>(PostureStatsCalculator.Period.THIS_WEEK);
    private final MutableLiveData<PostureStatsCalculator.Summary> summary = new MutableLiveData<>();

    public StatisticsViewModel(@NonNull Application application) {
        super(application);
        dao = new PostureHistoryDAO(application);
        refresh();
    }

    public LiveData<PostureStatsCalculator.Period> getSelectedPeriod() {
        return selectedPeriod;
    }

    public LiveData<PostureStatsCalculator.Summary> getSummary() {
        return summary;
    }

    public void setPeriod(PostureStatsCalculator.Period period) {
        if (period == null) return;
        selectedPeriod.setValue(period);
        refresh();
    }

    public void refresh() {
        // Flush any live BLE tracking progress so stats reflect the latest wearing seconds.
        BleSession.get(getApplication()).flushSessionCheckpoint();
        PostureStatsCalculator.Period period = selectedPeriod.getValue();
        if (period == null) period = PostureStatsCalculator.Period.THIS_WEEK;
        LocalDate today = LocalDate.now();
        PostureStatsCalculator.DateRange range = PostureStatsCalculator.rangeFor(period, today);
        List<PostureSessionRecord> records = dao.getSessionsBetween(
                range.start.toString(), range.end.toString());
        summary.setValue(PostureStatsCalculator.summarize(
                period, today, ZoneId.systemDefault(), records));
    }

    public void clearHistory() {
        dao.clearAll();
        refresh();
    }
}
