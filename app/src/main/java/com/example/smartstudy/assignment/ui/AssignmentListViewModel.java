package com.example.smartstudy.assignment.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.assignment.data.AssignmentDAO;
import com.example.smartstudy.assignment.data.AssignmentRules;
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.data.SubjectDAO;

import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel quản lý danh sách, bộ lọc và thao tác nhanh cho màn hình bài tập. */
public final class AssignmentListViewModel extends AndroidViewModel {
    public static final class UiState {
        public final boolean loading;
        public final String error;
        public final List<Assignment> allAssignments;
        public final List<Assignment> visibleAssignments;
        public final List<Subject> activeSubjects;
        public final ZoneId zone;
        public final int filterMode;
        public final long subjectIdFilter;
        public final String searchQuery;
        public final int sortMode;
        public final int openCount;
        public final int overdueCount;
        public final int doneCount;

        UiState(
                boolean loading,
                String error,
                List<Assignment> allAssignments,
                List<Assignment> visibleAssignments,
                List<Subject> activeSubjects,
                ZoneId zone,
                int filterMode,
                long subjectIdFilter,
                String searchQuery,
                int sortMode,
                int openCount,
                int overdueCount,
                int doneCount) {
            this.loading = loading;
            this.error = error;
            this.allAssignments = allAssignments;
            this.visibleAssignments = visibleAssignments;
            this.activeSubjects = activeSubjects;
            this.zone = zone;
            this.filterMode = filterMode;
            this.subjectIdFilter = subjectIdFilter;
            this.searchQuery = searchQuery;
            this.sortMode = sortMode;
            this.openCount = openCount;
            this.overdueCount = overdueCount;
            this.doneCount = doneCount;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final MutableLiveData<UiState> state = new MutableLiveData<>();
    private final Object stateLock = new Object();

    private int filterMode = AssignmentRules.FILTER_ALL;
    private long subjectIdFilter = 0L;
    private String searchQuery = "";
    private int sortMode = AssignmentRules.SORT_DUE_ASC;
    private List<Assignment> cachedAssignments = Collections.emptyList();
    private List<Subject> cachedSubjects = Collections.emptyList();
    private ZoneId cachedZone = ZoneId.of("Asia/Ho_Chi_Minh");

    public AssignmentListViewModel(@NonNull Application application) {
        super(application);
        state.setValue(new UiState(
                true, "", Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), cachedZone, filterMode, subjectIdFilter,
                searchQuery, sortMode, 0, 0, 0));
    }

    public LiveData<UiState> state() {
        return state;
    }

    public void reload() {
        publish(true, "");
        executor.execute(() -> {
            try {
                reloadSync();
            } catch (Exception failure) {
                publish(false, failure.getMessage() == null ? "Chưa tải được dữ liệu." : failure.getMessage());
            }
        });
    }

    public void setFilterMode(int mode) {
        synchronized (stateLock) {
            if (filterMode == mode) {
                return;
            }
            filterMode = mode;
        }
        publish(false, "");
    }

    public void setSubjectIdFilter(long subjectId) {
        synchronized (stateLock) {
            if (subjectIdFilter == subjectId) {
                return;
            }
            subjectIdFilter = subjectId;
        }
        publish(false, "");
    }

    public void setSearchQuery(String query) {
        String normalized = query == null ? "" : query;
        synchronized (stateLock) {
            if (searchQuery.equals(normalized)) {
                return;
            }
            searchQuery = normalized;
        }
        publish(false, "");
    }

    public void setSortMode(int mode) {
        synchronized (stateLock) {
            if (sortMode == mode) {
                return;
            }
            sortMode = mode;
        }
        publish(false, "");
    }

    public void toggleDone(Assignment assignment) {
        setDone(assignment.getId(), !assignment.isDone());
    }

    public void setDone(long id, boolean done) {
        updateStatus(id, done ? Assignment.STATUS_DONE : Assignment.STATUS_TODO);
    }

    public void cycleStatus(Assignment assignment) {
        updateStatus(assignment.getId(), AssignmentRules.nextStatus(assignment.getStatus()));
    }

    public void updateStatus(long id, String newStatus) {
        updateStatus(id, newStatus, null);
    }

    public void updateStatus(long id, String newStatus, Runnable onUpdated) {
        executor.execute(() -> {
            try {
                new AssignmentDAO(getApplication()).updateStatus(id, newStatus);
                reloadSync();
                if (onUpdated != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(onUpdated);
                }
            } catch (Exception failure) {
                publish(false, failure.getMessage() == null ? "Không cập nhật được trạng thái." : failure.getMessage());
            }
        });
    }

    public void delete(long id, Runnable onDeleted) {
        executor.execute(() -> {
            try {
                new AssignmentDAO(getApplication()).delete(id);
                reloadSync();
                if (onDeleted != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(onDeleted);
                }
            } catch (Exception failure) {
                publish(false, failure.getMessage() == null ? "Không xóa được bài tập." : failure.getMessage());
            }
        });
    }

    private void reloadSync() {
        AssignmentDAO assignmentDAO = new AssignmentDAO(getApplication());
        SubjectDAO subjectDAO = new SubjectDAO(getApplication());
        List<Assignment> all = assignmentDAO.getAll();
        List<Subject> subjects = subjectDAO.getActiveSubjects();
        ZoneId zone = safeZone(assignmentDAO.getTimeZoneId());
        synchronized (stateLock) {
            cachedAssignments = all;
            cachedSubjects = subjects;
            cachedZone = zone;
            if (subjectIdFilter > 0 && !containsSubject(subjects, subjectIdFilter)) {
                subjectIdFilter = 0L;
            }
        }
        publish(false, "");
    }

    private void publish(boolean loading, String error) {
        int currentFilterMode;
        long currentSubjectFilter;
        String currentSearchQuery;
        int currentSortMode;
        List<Assignment> assignmentsSnapshot;
        List<Subject> subjectsSnapshot;
        ZoneId zoneSnapshot;
        synchronized (stateLock) {
            currentFilterMode = filterMode;
            currentSubjectFilter = subjectIdFilter;
            currentSearchQuery = searchQuery;
            currentSortMode = sortMode;
            assignmentsSnapshot = cachedAssignments;
            subjectsSnapshot = cachedSubjects;
            zoneSnapshot = cachedZone;
        }

        long nowMs = System.currentTimeMillis();
        List<Assignment> visible = AssignmentRules.filterAndSort(
                assignmentsSnapshot,
                currentFilterMode,
                currentSubjectFilter,
                currentSearchQuery,
                currentSortMode,
                nowMs);
        int open = 0;
        int overdue = 0;
        int done = 0;
        for (Assignment item : assignmentsSnapshot) {
            if (currentSubjectFilter > 0 && item.getSubjectId() != currentSubjectFilter) {
                continue;
            }
            if (item.isDone()) {
                done++;
            } else {
                open++;
                if (AssignmentRules.isOverdue(item, nowMs)) {
                    overdue++;
                }
            }
        }
        state.postValue(new UiState(
                loading,
                error == null ? "" : error,
                assignmentsSnapshot,
                visible,
                subjectsSnapshot,
                zoneSnapshot,
                currentFilterMode,
                currentSubjectFilter,
                currentSearchQuery,
                currentSortMode,
                open,
                overdue,
                done));
    }

    private static boolean containsSubject(List<Subject> subjects, long id) {
        for (Subject s : subjects) {
            if (s.getId() == id) {
                return true;
            }
        }
        return false;
    }

    private static ZoneId safeZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (Exception ignored) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    @Override
    protected void onCleared() {
        executor.shutdown();
    }
}
