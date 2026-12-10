package com.example.smartstudy.study.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Model phiên học ánh xạ bảng study_sessions kèm thông tin môn học từ subjects. */
public final class StudySession {
    public static final String MODE_POMODORO = "pomodoro";
    public static final String MODE_FREE = "free";

    public static final String STATUS_PLANNED = "planned";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_PAUSED = "paused";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_CANCELLED = "cancelled";
    public static final String STATUS_INTERRUPTED = "interrupted";

    private final long id;
    private final long subjectId;
    @NonNull
    private final String subjectName;
    @NonNull
    private final String subjectColorHex;
    private final boolean subjectArchived;
    @Nullable
    private final Long deviceId;
    @Nullable
    private final String goal;
    @NonNull
    private final String mode;
    @Nullable
    private final Long scheduledAtMs;
    @Nullable
    private final Long startedAtMs;
    @Nullable
    private final Long endedAtMs;
    private final int plannedFocusSeconds;
    private final int focusSeconds;
    private final int trackedSeconds;
    private final int correctSeconds;
    private final int focusBlockSeconds;
    private final int shortBreakSeconds;
    private final int longBreakSeconds;
    private final int cyclesBeforeLongBreak;
    @NonNull
    private final String status;
    private final long createdAtMs;
    private final long updatedAtMs;

    public StudySession(
            long id,
            long subjectId,
            @NonNull String subjectName,
            @NonNull String subjectColorHex,
            boolean subjectArchived,
            @Nullable Long deviceId,
            @Nullable String goal,
            @NonNull String mode,
            @Nullable Long scheduledAtMs,
            @Nullable Long startedAtMs,
            @Nullable Long endedAtMs,
            int plannedFocusSeconds,
            int focusSeconds,
            int trackedSeconds,
            int correctSeconds,
            int focusBlockSeconds,
            int shortBreakSeconds,
            int longBreakSeconds,
            int cyclesBeforeLongBreak,
            @NonNull String status,
            long createdAtMs,
            long updatedAtMs) {
        this.id = id;
        this.subjectId = subjectId;
        this.subjectName = subjectName;
        this.subjectColorHex = subjectColorHex;
        this.subjectArchived = subjectArchived;
        this.deviceId = deviceId;
        this.goal = goal;
        this.mode = mode;
        this.scheduledAtMs = scheduledAtMs;
        this.startedAtMs = startedAtMs;
        this.endedAtMs = endedAtMs;
        this.plannedFocusSeconds = plannedFocusSeconds;
        this.focusSeconds = focusSeconds;
        this.trackedSeconds = trackedSeconds;
        this.correctSeconds = correctSeconds;
        this.focusBlockSeconds = focusBlockSeconds;
        this.shortBreakSeconds = shortBreakSeconds;
        this.longBreakSeconds = longBreakSeconds;
        this.cyclesBeforeLongBreak = cyclesBeforeLongBreak;
        this.status = status;
        this.createdAtMs = createdAtMs;
        this.updatedAtMs = updatedAtMs;
    }

    public long getId() {
        return id;
    }

    public long getSubjectId() {
        return subjectId;
    }

    @NonNull
    public String getSubjectName() {
        return subjectName;
    }

    @NonNull
    public String getSubjectColorHex() {
        return subjectColorHex;
    }

    public boolean isSubjectArchived() {
        return subjectArchived;
    }

    @Nullable
    public Long getDeviceId() {
        return deviceId;
    }

    @Nullable
    public String getGoal() {
        return goal;
    }

    @NonNull
    public String getMode() {
        return mode;
    }

    @Nullable
    public Long getScheduledAtMs() {
        return scheduledAtMs;
    }

    @Nullable
    public Long getStartedAtMs() {
        return startedAtMs;
    }

    @Nullable
    public Long getEndedAtMs() {
        return endedAtMs;
    }

    public int getPlannedFocusSeconds() {
        return plannedFocusSeconds;
    }

    public int getFocusSeconds() {
        return focusSeconds;
    }

    public int getTrackedSeconds() {
        return trackedSeconds;
    }

    public int getCorrectSeconds() {
        return correctSeconds;
    }

    public int getFocusBlockSeconds() {
        return focusBlockSeconds;
    }

    public int getShortBreakSeconds() {
        return shortBreakSeconds;
    }

    public int getLongBreakSeconds() {
        return longBreakSeconds;
    }

    public int getCyclesBeforeLongBreak() {
        return cyclesBeforeLongBreak;
    }

    @NonNull
    public String getStatus() {
        return status;
    }

    public long getCreatedAtMs() {
        return createdAtMs;
    }

    public long getUpdatedAtMs() {
        return updatedAtMs;
    }

    public boolean isActive() {
        return STATUS_RUNNING.equals(status) || STATUS_PAUSED.equals(status);
    }

    public boolean isRunning() {
        return STATUS_RUNNING.equals(status);
    }

    public boolean isPaused() {
        return STATUS_PAUSED.equals(status);
    }

    public boolean isPomodoro() {
        return MODE_POMODORO.equals(mode);
    }
}
