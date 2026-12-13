package com.example.smartstudy.study.ui;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.assignment.data.AssignmentDAO;
import com.example.smartstudy.notifications.NotificationInbox;
import com.example.smartstudy.study.data.StudyRules;
import com.example.smartstudy.study.data.StudyRuntimeCheckpoint;
import com.example.smartstudy.study.data.StudySession;
import com.example.smartstudy.study.data.StudySessionDAO;
import com.example.smartstudy.study.data.StudySettings;
import com.example.smartstudy.study.data.StudySettingsDAO;
import com.example.smartstudy.study.reminder.PomodoroReminders;
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.data.SubjectDAO;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel giữ bộ đếm phiên học sống và bảo toàn thời gian còn lại từng pha khi chuyển tab. */
public final class StudySessionViewModel extends AndroidViewModel {
    private static final int CHECKPOINT_INTERVAL_SECONDS = 15;
    private static final int RECENT_LIMIT = 0;

    public static final class UiState {
        public final boolean loading;
        public final boolean busy;
        public final StudySettings settings;
        public final List<Subject> activeSubjects;
        public final List<Assignment> openAssignments;
        public final StudySession activeSession;
        public final long activeLinkedAssignmentId;
        public final int assignmentSyncVersion;
        public final StudyRules.PomodoroPhase phase;
        public final int displayClockSeconds;
        public final int phaseTotalSeconds;
        public final int liveFocusSeconds;
        public final int completedFocusBlocks;
        public final int completedShortBreaks;
        public final int completedLongBreaks;
        public final long todayTotalFocusSeconds;
        public final List<StudySession> recentSessions;
        public final ZoneId zone;
        public final String notice;
        public final String toastMessage;
        public final int phaseAlertEvent;

        UiState(
                boolean loading,
                boolean busy,
                StudySettings settings,
                List<Subject> activeSubjects,
                List<Assignment> openAssignments,
                StudySession activeSession,
                long activeLinkedAssignmentId,
                int assignmentSyncVersion,
                StudyRules.PomodoroPhase phase,
                int displayClockSeconds,
                int phaseTotalSeconds,
                int liveFocusSeconds,
                int completedFocusBlocks,
                int completedShortBreaks,
                int completedLongBreaks,
                long todayTotalFocusSeconds,
                List<StudySession> recentSessions,
                ZoneId zone,
                String notice,
                String toastMessage,
                int phaseAlertEvent) {
            this.loading = loading;
            this.busy = busy;
            this.settings = settings;
            this.activeSubjects = activeSubjects;
            this.openAssignments = openAssignments;
            this.activeSession = activeSession;
            this.activeLinkedAssignmentId = activeLinkedAssignmentId;
            this.assignmentSyncVersion = assignmentSyncVersion;
            this.phase = phase;
            this.displayClockSeconds = displayClockSeconds;
            this.phaseTotalSeconds = phaseTotalSeconds;
            this.liveFocusSeconds = liveFocusSeconds;
            this.completedFocusBlocks = completedFocusBlocks;
            this.completedShortBreaks = completedShortBreaks;
            this.completedLongBreaks = completedLongBreaks;
            this.todayTotalFocusSeconds = todayTotalFocusSeconds;
            this.recentSessions = recentSessions;
            this.zone = zone;
            this.notice = notice;
            this.toastMessage = toastMessage;
            this.phaseAlertEvent = phaseAlertEvent;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final StudyRuntimeCheckpoint runtimeCheckpoint;
    private final MutableLiveData<UiState> state = new MutableLiveData<>();

    private boolean initialized;
    private boolean busy;
    private StudySettings cachedSettings = StudySettings.defaults();
    private List<Subject> cachedSubjects = Collections.emptyList();
    private List<Assignment> cachedOpenAssignments = Collections.emptyList();
    private List<StudySession> cachedRecent = Collections.emptyList();
    private StudySession activeSession;
    private long activeLinkedAssignmentId = 0L;
    private int assignmentSyncVersion = 0;
    private String pomodoroOwner;
    private long todayBaseWithoutActiveSeconds;
    private long activeDayStartMs;
    private long activeDayEndMs;
    private ZoneId cachedZone = ZoneId.of(StudySettings.DEFAULT_TIME_ZONE_ID);

    private StudyRules.PomodoroPhase phase = StudyRules.PomodoroPhase.FOCUS;
    private int focusRemainingSeconds;
    private int shortBreakRemainingSeconds;
    private int longBreakRemainingSeconds;
    private int liveFocusSeconds;
    private int completedFocusBlocks;
    private int completedShortBreaks;
    private int completedLongBreaks;
    private int phaseAlertEvent;
    private String notice = "";
    private String toastMessage = "";

    private long lastTickElapsedMs;
    private int secondsSinceCheckpoint;
    private boolean tickerScheduled;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            tickerScheduled = false;
            if (activeSession == null || !activeSession.isRunning()) {
                return;
            }
            long nowElapsed = SystemClock.elapsedRealtime();
            int elapsed = (int) ((nowElapsed - lastTickElapsedMs) / 1000L);
            if (elapsed > 0) {
                lastTickElapsedMs += elapsed * 1000L;
                onTimerElapsed(elapsed);
            }
            if (activeSession != null && activeSession.isRunning()) {
                scheduleNextTick();
            }
        }
    };

    public StudySessionViewModel(@NonNull Application application) {
        super(application);
        runtimeCheckpoint = new StudyRuntimeCheckpoint(application);
        state.setValue(new UiState(
                true, false, cachedSettings, cachedSubjects, cachedOpenAssignments,
                null, 0L, 0, phase, cachedSettings.getFocusBlockSeconds(),
                cachedSettings.getFocusBlockSeconds(),
                0, 0, 0, 0, 0L, cachedRecent, cachedZone, "", "", 0));
    }

    public LiveData<UiState> state() {
        return state;
    }

    public void refreshData() {
        String owner = NotificationInbox.owner(getApplication());
        executor.execute(() -> {
            try {
                StudySettingsDAO settingsDAO = new StudySettingsDAO(getApplication());
                StudySessionDAO sessionDAO = new StudySessionDAO(getApplication());
                SubjectDAO subjectDAO = new SubjectDAO(getApplication());
                AssignmentDAO assignmentDAO = new AssignmentDAO(getApplication());

                StudySettings loadedSettings = settingsDAO.getSettings();
                ZoneId zone = safeZone(loadedSettings.getTimeZoneId());
                List<Subject> loadedSubjects = subjectDAO.getActiveSubjects();
                List<Assignment> loadedOpenAssignments = loadOpenAssignments(assignmentDAO);
                List<StudySession> loadedRecent = sessionDAO.getRecentFinished(RECENT_LIMIT);

                long nowMs = System.currentTimeMillis();
                LocalDate today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
                long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
                long dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                long todaySum = sessionDAO.getTodayFocusSeconds(dayStart, dayEnd);

                StudySession dbActive = sessionDAO.getActiveSession();

                mainHandler.post(() -> {
                    if (!NotificationInbox.isCurrentOwner(getApplication(), owner)) return;
                    cachedSettings = loadedSettings;
                    cachedZone = zone;
                    cachedSubjects = loadedSubjects;
                    cachedOpenAssignments = loadedOpenAssignments;
                    cachedRecent = loadedRecent;
                    activeDayStartMs = dayStart;
                    activeDayEndMs = dayEnd;

                    if (!initialized) {
                        initialized = true;
                        if (dbActive != null) {
                            pomodoroOwner = owner;
                            restoreInitialActiveSession(dbActive, todaySum);
                        } else {
                            PomodoroReminders.cancel(getApplication(), owner);
                            runtimeCheckpoint.clear();
                            activeSession = null;
                            activeLinkedAssignmentId = 0L;
                            todayBaseWithoutActiveSeconds = todaySum;
                            publish(false);
                        }
                    } else {
                        if (dbActive == null) {
                            stopTicker();
                            activeSession = null;
                            activeLinkedAssignmentId = 0L;
                            todayBaseWithoutActiveSeconds = todaySum;
                        } else if (activeSession == null || activeSession.getId() != dbActive.getId()) {
                            pomodoroOwner = owner;
                            restoreInitialActiveSession(dbActive, todaySum);
                            return;
                        } else {
                            if (activeSession.isRunning()) {
                                syncElapsedBeforeAction();
                            }
                            todayBaseWithoutActiveSeconds = Math.max(0L, todaySum - dbActive.getFocusSeconds());
                        }
                        publish(false);
                    }
                });
            } catch (Exception failure) {
                mainHandler.post(() -> {
                    notice = failure.getMessage() == null
                            ? "Chưa tải được dữ liệu phiên học."
                            : failure.getMessage();
                    publish(false);
                });
            }
        });
    }

    private void restoreInitialActiveSession(StudySession dbActive, long todaySumWithActive) {
        activeSession = dbActive;
        liveFocusSeconds = dbActive.getFocusSeconds();
        todayBaseWithoutActiveSeconds = Math.max(0L, todaySumWithActive - dbActive.getFocusSeconds());

        int defFocus = Math.max(1, dbActive.getFocusBlockSeconds());
        int defShort = Math.max(1, dbActive.getShortBreakSeconds());
        int defLong = Math.max(1, dbActive.getLongBreakSeconds());

        StudyRuntimeCheckpoint.Snapshot snap = runtimeCheckpoint.loadForSession(
                dbActive.getId(), defFocus, defShort, defLong);
        activeLinkedAssignmentId = snap != null ? snap.linkedAssignmentId : 0L;
        if (dbActive.isPomodoro()) {
            if (snap != null) {
                phase = snap.phase;
                focusRemainingSeconds = snap.focusRemainingSeconds > 0
                        ? snap.focusRemainingSeconds : defFocus;
                shortBreakRemainingSeconds = snap.shortBreakRemainingSeconds > 0
                        ? snap.shortBreakRemainingSeconds : defShort;
                longBreakRemainingSeconds = snap.longBreakRemainingSeconds > 0
                        ? snap.longBreakRemainingSeconds : defLong;
                completedFocusBlocks = snap.completedFocusBlocks;
                completedShortBreaks = snap.completedShortBreaks;
                completedLongBreaks = snap.completedLongBreaks;
            } else {
                phase = StudyRules.PomodoroPhase.FOCUS;
                completedFocusBlocks = liveFocusSeconds / defFocus;
                completedShortBreaks = 0;
                completedLongBreaks = 0;
                int intoCurrent = liveFocusSeconds % defFocus;
                focusRemainingSeconds = intoCurrent == 0 ? defFocus : (defFocus - intoCurrent);
                shortBreakRemainingSeconds = defShort;
                longBreakRemainingSeconds = defLong;
            }
        } else {
            phase = StudyRules.PomodoroPhase.FOCUS;
            focusRemainingSeconds = liveFocusSeconds;
            shortBreakRemainingSeconds = defShort;
            longBreakRemainingSeconds = defLong;
            completedFocusBlocks = 0;
            completedShortBreaks = 0;
            completedLongBreaks = 0;
        }

        if (dbActive.isRunning()) {
            PomodoroReminders.completePhases(getApplication(), pomodoroOwner);
            busy = true;
            publish(false);
            executor.execute(() -> {
                try {
                    StudySession paused = new StudySessionDAO(getApplication())
                            .pauseSession(dbActive.getId(), liveFocusSeconds);
                    runtimeCheckpoint.save(
                            paused.getId(),
                            phase,
                            focusRemainingSeconds,
                            shortBreakRemainingSeconds,
                            longBreakRemainingSeconds,
                            completedFocusBlocks,
                            completedShortBreaks,
                            completedLongBreaks,
                            activeLinkedAssignmentId);
                    mainHandler.post(() -> {
                        activeSession = paused;
                        busy = false;
                        notice = "Phiên học trước đã được khôi phục ở trạng thái Tạm dừng để bảo toàn số liệu.";
                        publish(false);
                    });
                } catch (Exception failure) {
                    mainHandler.post(() -> {
                        busy = false;
                        notice = failure.getMessage() == null
                                ? "Không khôi phục được phiên học."
                                : failure.getMessage();
                        publish(false);
                    });
                }
            });
        } else {
            publish(false);
        }
    }

    public void startSession(long subjectId, String goal, String mode) {
        startSession(subjectId, goal, mode, StudyRules.PomodoroPhase.FOCUS, 0L);
    }

    public void startSession(
            long subjectId,
            String goal,
            String mode,
            StudyRules.PomodoroPhase initialPhase) {
        startSession(subjectId, goal, mode, initialPhase, 0L);
    }

    public void startSession(
            long subjectId,
            String goal,
            String mode,
            StudyRules.PomodoroPhase initialPhase,
            long linkedAssignmentId) {
        if (busy) {
            return;
        }
        try {
            int previewPlannedSeconds = Math.max(60, cachedSettings.getFocusBlockSeconds());
            StudyRules.validateStartInput(subjectId, mode, previewPlannedSeconds);
        } catch (IllegalArgumentException invalid) {
            notice = invalid.getMessage();
            publish(false);
            return;
        }

        final StudyRules.PomodoroPhase startPhase =
                StudySession.MODE_POMODORO.equals(mode) && initialPhase != null
                        ? initialPhase
                        : StudyRules.PomodoroPhase.FOCUS;
        final String owner = NotificationInbox.owner(getApplication());
        final long targetAssignmentId = Math.max(0L, linkedAssignmentId);
        busy = true;
        notice = "";
        publish(false);

        executor.execute(() -> {
            try {
                StudySettingsDAO settingsDAO = new StudySettingsDAO(getApplication());
                StudySessionDAO sessionDAO = new StudySessionDAO(getApplication());
                AssignmentDAO assignmentDAO = new AssignmentDAO(getApplication());
                StudySettings currentSettings = settingsDAO.getSettings();
                int plannedSeconds = Math.max(60, currentSettings.getFocusBlockSeconds());
                StudySession started = sessionDAO.startSession(
                        subjectId, goal, mode, plannedSeconds, currentSettings);
                boolean assignmentUpdated = false;
                if (targetAssignmentId > 0L) {
                    try {
                        assignmentDAO.updateStatus(targetAssignmentId, Assignment.STATUS_IN_PROGRESS);
                        assignmentUpdated = true;
                    } catch (Exception ignored) {
                    }
                }
                List<Subject> refreshedSubjects = new SubjectDAO(getApplication()).getActiveSubjects();
                List<Assignment> refreshedOpenAssignments = loadOpenAssignments(assignmentDAO);

                ZoneId zone = safeZone(currentSettings.getTimeZoneId());
                long nowMs = System.currentTimeMillis();
                LocalDate today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
                long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
                long dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                long todaySum = sessionDAO.getTodayFocusSeconds(dayStart, dayEnd);

                int initFocus = started.isPomodoro() ? started.getFocusBlockSeconds() : 0;
                int initShort = started.getShortBreakSeconds();
                int initLong = started.getLongBreakSeconds();
                long savedAssignmentId = assignmentUpdated ? targetAssignmentId : 0L;
                runtimeCheckpoint.save(
                        started.getId(), startPhase, initFocus, initShort, initLong,
                        0, 0, 0, savedAssignmentId);

                final boolean notifyAssignmentSync = assignmentUpdated;
                mainHandler.post(() -> {
                    if (!NotificationInbox.isCurrentOwner(getApplication(), owner)) return;
                    cachedSettings = currentSettings;
                    cachedSubjects = refreshedSubjects;
                    cachedOpenAssignments = refreshedOpenAssignments;
                    cachedZone = zone;
                    activeDayStartMs = dayStart;
                    activeDayEndMs = dayEnd;
                    todayBaseWithoutActiveSeconds = Math.max(0L, todaySum - started.getFocusSeconds());
                    activeSession = started;
                    activeLinkedAssignmentId = savedAssignmentId;
                    if (notifyAssignmentSync) {
                        assignmentSyncVersion++;
                    }
                    pomodoroOwner = owner;
                    phase = startPhase;
                    focusRemainingSeconds = initFocus;
                    shortBreakRemainingSeconds = initShort;
                    longBreakRemainingSeconds = initLong;
                    liveFocusSeconds = 0;
                    completedFocusBlocks = 0;
                    completedShortBreaks = 0;
                    completedLongBreaks = 0;
                    secondsSinceCheckpoint = 0;
                    busy = false;
                    lastTickElapsedMs = SystemClock.elapsedRealtime();
                    scheduleNextTick();
                    publish(false);
                });
            } catch (Exception failure) {
                mainHandler.post(() -> {
                    busy = false;
                    notice = failure.getMessage() == null
                            ? "Không thể bắt đầu phiên học."
                            : failure.getMessage();
                    publish(false);
                });
            }
        });
    }

    /** Chuyển giữa Tập trung / Nghỉ ngắn / Nghỉ dài mà vẫn giữ nguyên thời gian còn lại của từng pha. */
    public void switchPhase(StudyRules.PomodoroPhase targetPhase) {
        if (busy || activeSession == null || !activeSession.isPomodoro() || targetPhase == null) {
            return;
        }
        if (phase == targetPhase) {
            return;
        }
        if (activeSession.isRunning()) {
            syncElapsedBeforeAction();
        }
        phase = targetPhase;
        if (currentPhaseRemaining() <= 0) {
            setCurrentPhaseRemaining(StudyRules.blockDurationSeconds(
                    targetPhase,
                    activeSession.getFocusBlockSeconds(),
                    activeSession.getShortBreakSeconds(),
                    activeSession.getLongBreakSeconds()));
        }
        lastTickElapsedMs = SystemClock.elapsedRealtime();
        persistCheckpointAsync();
        publish(false);
    }

    public void pauseSession() {
        if (busy || activeSession == null || !activeSession.isRunning()) {
            return;
        }
        syncElapsedBeforeAction();
        stopTicker();
        final long sessionId = activeSession.getId();
        final int snapshotFocus = liveFocusSeconds;
        busy = true;
        publish(false);

        executor.execute(() -> {
            try {
                StudySession paused = new StudySessionDAO(getApplication())
                        .pauseSession(sessionId, snapshotFocus);
                runtimeCheckpoint.save(
                        sessionId,
                        phase,
                        focusRemainingSeconds,
                        shortBreakRemainingSeconds,
                        longBreakRemainingSeconds,
                        completedFocusBlocks,
                        completedShortBreaks,
                        completedLongBreaks,
                        activeLinkedAssignmentId);
                mainHandler.post(() -> {
                    activeSession = paused;
                    busy = false;
                    secondsSinceCheckpoint = 0;
                    publish(false);
                });
            } catch (Exception failure) {
                mainHandler.post(() -> {
                    busy = false;
                    notice = failure.getMessage() == null
                            ? "Không tạm dừng được phiên học."
                            : failure.getMessage();
                    publish(false);
                });
            }
        });
    }

    public void resumeSession() {
        if (busy || activeSession == null || !activeSession.isPaused()) {
            return;
        }
        final long sessionId = activeSession.getId();
        busy = true;
        notice = "";
        publish(false);

        executor.execute(() -> {
            try {
                StudySession resumed = new StudySessionDAO(getApplication()).resumeSession(sessionId);
                mainHandler.post(() -> {
                    activeSession = resumed;
                    busy = false;
                    lastTickElapsedMs = SystemClock.elapsedRealtime();
                    secondsSinceCheckpoint = 0;
                    scheduleNextTick();
                    publish(false);
                });
            } catch (Exception failure) {
                mainHandler.post(() -> {
                    busy = false;
                    notice = failure.getMessage() == null
                            ? "Không thể tiếp tục phiên học."
                            : failure.getMessage();
                    publish(false);
                });
            }
        });
    }

    public void skipBreak() {
        if (busy || activeSession == null || !activeSession.isPomodoro()
                || phase == StudyRules.PomodoroPhase.FOCUS) {
            return;
        }
        if (activeSession.isRunning()) {
            syncElapsedBeforeAction();
        }
        // Reset pha nghỉ vừa bỏ qua về đủ thời lượng, giữ nguyên thời gian Tập trung đã lưu nếu > 0.
        setCurrentPhaseRemaining(StudyRules.blockDurationSeconds(
                phase,
                activeSession.getFocusBlockSeconds(),
                activeSession.getShortBreakSeconds(),
                activeSession.getLongBreakSeconds()));
        phase = StudyRules.PomodoroPhase.FOCUS;
        if (focusRemainingSeconds <= 0) {
            focusRemainingSeconds = activeSession.getFocusBlockSeconds();
        }
        runtimeCheckpoint.save(
                activeSession.getId(),
                phase,
                focusRemainingSeconds,
                shortBreakRemainingSeconds,
                longBreakRemainingSeconds,
                completedFocusBlocks,
                completedShortBreaks,
                completedLongBreaks,
                activeLinkedAssignmentId);
        lastTickElapsedMs = SystemClock.elapsedRealtime();
        notice = "";
        publish(false);
    }

    public void finishSession(String terminalStatus, String successToast) {
        if (busy || activeSession == null) {
            return;
        }
        if (activeSession.isRunning()) {
            syncElapsedBeforeAction();
        }
        stopTicker();
        final long sessionId = activeSession.getId();
        final long linkedId = activeLinkedAssignmentId;
        final int finalFocus = liveFocusSeconds;
        busy = true;
        publish(false);

        executor.execute(() -> {
            try {
                StudySessionDAO sessionDAO = new StudySessionDAO(getApplication());
                AssignmentDAO assignmentDAO = new AssignmentDAO(getApplication());
                sessionDAO.finishSession(sessionId, finalFocus, terminalStatus);
                boolean markedDone = false;
                if (StudySession.STATUS_COMPLETED.equals(terminalStatus) && linkedId > 0L) {
                    try {
                        assignmentDAO.updateStatus(linkedId, Assignment.STATUS_DONE);
                        markedDone = true;
                    } catch (Exception ignored) {
                    }
                }
                runtimeCheckpoint.clear();

                List<StudySession> recent = sessionDAO.getRecentFinished(RECENT_LIMIT);
                List<Assignment> refreshedOpenAssignments = loadOpenAssignments(assignmentDAO);
                long todaySum = sessionDAO.getTodayFocusSeconds(activeDayStartMs, activeDayEndMs);
                final String finalToast = markedDone
                        ? getApplication().getString(R.string.study_session_saved_with_assignment_done)
                        : successToast;
                final boolean notifySync = markedDone;

                mainHandler.post(() -> {
                    activeSession = null;
                    activeLinkedAssignmentId = 0L;
                    cachedRecent = recent;
                    cachedOpenAssignments = refreshedOpenAssignments;
                    if (notifySync) {
                        assignmentSyncVersion++;
                    }
                    todayBaseWithoutActiveSeconds = todaySum;
                    phase = StudyRules.PomodoroPhase.FOCUS;
                    focusRemainingSeconds = 0;
                    shortBreakRemainingSeconds = 0;
                    longBreakRemainingSeconds = 0;
                    liveFocusSeconds = 0;
                    completedFocusBlocks = 0;
                    completedShortBreaks = 0;
                    completedLongBreaks = 0;
                    secondsSinceCheckpoint = 0;
                    busy = false;
                    notice = "";
                    toastMessage = finalToast;
                    publish(false);
                });
            } catch (Exception failure) {
                mainHandler.post(() -> {
                    busy = false;
                    notice = failure.getMessage() == null
                            ? "Không kết thúc được phiên học."
                            : failure.getMessage();
                    publish(false);
                });
            }
        });
    }

    public void checkpointIfRunning() {
        if (activeSession == null || !activeSession.isRunning()) {
            return;
        }
        syncElapsedBeforeAction();
        persistCheckpointAsync();
    }

    public void clearToastMessage() {
        toastMessage = "";
        publish(false);
    }

    private void syncElapsedBeforeAction() {
        if (activeSession == null || !activeSession.isRunning()) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        int elapsed = (int) ((nowElapsed - lastTickElapsedMs) / 1000L);
        if (elapsed > 0) {
            lastTickElapsedMs += elapsed * 1000L;
            onTimerElapsed(elapsed);
        }
    }

    private void onTimerElapsed(int elapsedSeconds) {
        if (activeSession == null || !activeSession.isRunning() || elapsedSeconds <= 0) {
            return;
        }
        boolean shouldCheckpoint = false;
        if (activeSession.isPomodoro()) {
            StudyRules.PomodoroPhase previousPhase = phase;
            int currentRemaining = currentPhaseRemaining();
            StudyRules.TimerAdvanceResult res = StudyRules.advancePomodoro(
                    phase,
                    currentRemaining,
                    completedFocusBlocks,
                    elapsedSeconds,
                    activeSession.getFocusBlockSeconds(),
                    activeSession.getShortBreakSeconds(),
                    activeSession.getLongBreakSeconds(),
                    activeSession.getCyclesBeforeLongBreak());
            liveFocusSeconds += res.addedFocusSeconds;
            completedFocusBlocks = res.completedFocusBlocks;
            if (res.phaseTransitioned) {
                PomodoroReminders.completePhases(getApplication(), pomodoroOwner);
                // Pha vừa chạy hết được reset về đầy block cho lượt sau.
                setPhaseRemaining(previousPhase, StudyRules.blockDurationSeconds(
                        previousPhase,
                        activeSession.getFocusBlockSeconds(),
                        activeSession.getShortBreakSeconds(),
                        activeSession.getLongBreakSeconds()));
                if (previousPhase == StudyRules.PomodoroPhase.SHORT_BREAK) {
                    completedShortBreaks++;
                } else if (previousPhase == StudyRules.PomodoroPhase.LONG_BREAK) {
                    completedLongBreaks++;
                }
                phase = res.nextPhase;
                setCurrentPhaseRemaining(res.nextPhaseRemainingSeconds);
                phaseAlertEvent++;
                shouldCheckpoint = true;
            } else {
                setCurrentPhaseRemaining(res.nextPhaseRemainingSeconds);
            }
        } else {
            liveFocusSeconds += elapsedSeconds;
            focusRemainingSeconds = liveFocusSeconds;
        }

        secondsSinceCheckpoint += elapsedSeconds;
        if (shouldCheckpoint || secondsSinceCheckpoint >= CHECKPOINT_INTERVAL_SECONDS) {
            secondsSinceCheckpoint = 0;
            persistCheckpointAsync();
        }
        publish(false);
    }

    private int currentPhaseRemaining() {
        return getPhaseRemaining(phase);
    }

    private int getPhaseRemaining(StudyRules.PomodoroPhase target) {
        if (target == StudyRules.PomodoroPhase.SHORT_BREAK) {
            return shortBreakRemainingSeconds;
        }
        if (target == StudyRules.PomodoroPhase.LONG_BREAK) {
            return longBreakRemainingSeconds;
        }
        return focusRemainingSeconds;
    }

    private void setCurrentPhaseRemaining(int seconds) {
        setPhaseRemaining(phase, seconds);
    }

    private void setPhaseRemaining(StudyRules.PomodoroPhase target, int seconds) {
        int clamped = Math.max(0, seconds);
        if (target == StudyRules.PomodoroPhase.SHORT_BREAK) {
            shortBreakRemainingSeconds = clamped;
        } else if (target == StudyRules.PomodoroPhase.LONG_BREAK) {
            longBreakRemainingSeconds = clamped;
        } else {
            focusRemainingSeconds = clamped;
        }
    }

    private void persistCheckpointAsync() {
        if (activeSession == null) {
            return;
        }
        final long sessionId = activeSession.getId();
        final int focusSnapshot = liveFocusSeconds;
        final StudyRules.PomodoroPhase phaseSnapshot = phase;
        final int focusRemSnapshot = focusRemainingSeconds;
        final int shortRemSnapshot = shortBreakRemainingSeconds;
        final int longRemSnapshot = longBreakRemainingSeconds;
        final int blocksSnapshot = completedFocusBlocks;
        final int shortSnapshot = completedShortBreaks;
        final int longSnapshot = completedLongBreaks;

        runtimeCheckpoint.save(
                sessionId,
                phaseSnapshot,
                focusRemSnapshot,
                shortRemSnapshot,
                longRemSnapshot,
                blocksSnapshot,
                shortSnapshot,
                longSnapshot,
                activeLinkedAssignmentId);
        executor.execute(() -> {
            try {
                new StudySessionDAO(getApplication()).checkpointProgress(sessionId, focusSnapshot);
            } catch (Exception ignored) {
            }
        });
    }

    private void scheduleNextTick() {
        if (tickerScheduled) {
            return;
        }
        tickerScheduled = true;
        mainHandler.postDelayed(tickRunnable, 1000L);
    }

    private void stopTicker() {
        mainHandler.removeCallbacks(tickRunnable);
        tickerScheduled = false;
    }

    private void publish(boolean loading) {
        updatePomodoroReminder();
        long activeTodayContribution = 0L;
        if (activeSession != null && activeSession.getStartedAtMs() != null
                && activeSession.getStartedAtMs() >= activeDayStartMs
                && activeSession.getStartedAtMs() < activeDayEndMs) {
            activeTodayContribution = liveFocusSeconds;
        }
        long todayTotal = todayBaseWithoutActiveSeconds + activeTodayContribution;
        int clockSeconds;
        int phaseTotal;
        if (activeSession == null) {
            clockSeconds = cachedSettings.getFocusBlockSeconds();
            phaseTotal = cachedSettings.getFocusBlockSeconds();
        } else if (activeSession.isPomodoro()) {
            clockSeconds = currentPhaseRemaining();
            phaseTotal = StudyRules.blockDurationSeconds(
                    phase,
                    activeSession.getFocusBlockSeconds(),
                    activeSession.getShortBreakSeconds(),
                    activeSession.getLongBreakSeconds());
        } else {
            clockSeconds = liveFocusSeconds;
            phaseTotal = Math.max(1, activeSession.getPlannedFocusSeconds());
        }

        state.setValue(new UiState(
                loading,
                busy,
                cachedSettings,
                cachedSubjects,
                cachedOpenAssignments,
                activeSession,
                activeLinkedAssignmentId,
                assignmentSyncVersion,
                phase,
                clockSeconds,
                phaseTotal,
                liveFocusSeconds,
                completedFocusBlocks,
                completedShortBreaks,
                completedLongBreaks,
                todayTotal,
                cachedRecent,
                cachedZone,
                notice,
                toastMessage,
                phaseAlertEvent));
    }

    private static List<Assignment> loadOpenAssignments(AssignmentDAO dao) {
        List<Assignment> all = dao.getAll();
        List<Assignment> open = new ArrayList<>();
        for (Assignment a : all) {
            if (!a.isDone()) {
                open.add(a);
            }
        }
        return open;
    }

    private void updatePomodoroReminder() {
        if (pomodoroOwner == null || !NotificationInbox.isCurrentOwner(getApplication(), pomodoroOwner)) return;
        if (busy || activeSession == null || !activeSession.isPomodoro() || !activeSession.isRunning()
                || activeSession.getStartedAtMs() == null || lastTickElapsedMs <= 0) {
            PomodoroReminders.cancel(getApplication(), pomodoroOwner);
            return;
        }
        boolean focusing = phase == StudyRules.PomodoroPhase.FOCUS;
        int breakSeconds = focusing ? StudyRules.blockDurationSeconds(
                StudyRules.nextPhaseAfterFocus(completedFocusBlocks + 1, activeSession.getCyclesBeforeLongBreak()),
                activeSession.getFocusBlockSeconds(), activeSession.getShortBreakSeconds(),
                activeSession.getLongBreakSeconds()) : 0;
        long deadline = lastTickElapsedMs + Math.max(1, currentPhaseRemaining()) * 1000L;
        PomodoroReminders.arm(getApplication(), pomodoroOwner, activeSession, deadline, focusing, breakSeconds);
    }

    private static ZoneId safeZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (Exception ignored) {
            return ZoneId.of(StudySettings.DEFAULT_TIME_ZONE_ID);
        }
    }

    @Override
    protected void onCleared() {
        stopTicker();
        executor.shutdown();
    }
}
