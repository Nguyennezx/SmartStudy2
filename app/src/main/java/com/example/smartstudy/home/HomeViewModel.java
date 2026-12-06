package com.example.smartstudy.home;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import com.example.smartstudy.R;
import com.example.smartstudy.home.data.HomeDAO;
import com.example.smartstudy.home.data.HomeSnapshot;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Giữ dữ liệu qua xoay màn hình; Fragment không chạy SQL. */
public class HomeViewModel extends AndroidViewModel {
    private static final String SELECTED_TAB = "home_selected_tab";
    public static final class State {
        public final HomeSnapshot data;
        public final boolean loading;
        public final String error;
        State(HomeSnapshot data, boolean loading, String error) {
            this.data = data; this.loading = loading; this.error = error;
        }
    }
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(null, false, ""));
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SavedStateHandle savedState;
    private boolean loading, deletingSchedule, cleared;
    public HomeViewModel(Application app, SavedStateHandle savedState) {
        super(app);
        this.savedState = savedState;
    }

    int selectedTab() {
        Integer tab = savedState.get(SELECTED_TAB);
        return tab == null ? R.id.home_tab_lessons : tab;
    }

    void selectTab(int tab) {
        savedState.set(SELECTED_TAB, tab);
    }

    public LiveData<State> state() { return state; }
    public void reload() {
        if (loading || deletingSchedule || cleared) return;
        loading = true;
        state.setValue(new State(state.getValue().data, true, ""));
        executor.execute(() -> {
            HomeSnapshot data = null;
            String error = "";
            try { data = new HomeDAO(getApplication()).load(Instant.now()); }
            catch (Exception failure) {
                android.util.Log.e("Home", "Không đọc được dữ liệu hôm nay", failure);
                error = "Chưa tải được dữ liệu. Chạm để thử lại.";
            }
            HomeSnapshot result = data;
            String message = error;
            main.post(() -> {
                loading = false;
                if (!cleared && !deletingSchedule) state.setValue(new State(result, false, message));
            });
        });
    }

    boolean isDeletingSchedule() { return deletingSchedule; }

    void deleteSchedule(long id, Consumer<Boolean> onComplete) {
        if (deletingSchedule || cleared) return;
        deletingSchedule = true;
        executor.execute(() -> {
            boolean deleted = false;
            try {
                deleted = new ScheduleDAO(getApplication()).delete(id);
            } catch (Exception error) {
                android.util.Log.e("Home", "Không xóa được lịch học", error);
            }
            boolean success = deleted;
            main.post(() -> {
                deletingSchedule = false;
                if (!cleared) {
                    reload();
                    onComplete.accept(success);
                }
            });
        });
    }

    @Override protected void onCleared() { cleared = true; executor.shutdown(); }
}
