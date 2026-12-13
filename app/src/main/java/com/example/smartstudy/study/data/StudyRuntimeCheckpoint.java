package com.example.smartstudy.study.data;

import android.content.Context;
import android.content.SharedPreferences;

/** Lưu trạng thái pha Pomodoro và thời gian còn lại từng pha để khôi phục chính xác. */
public final class StudyRuntimeCheckpoint {
    private static final String PREFS_NAME = "study_session_runtime";
    private static final String KEY_SESSION_ID = "session_id";
    private static final String KEY_PHASE = "phase";
    private static final String KEY_PHASE_REMAINING = "phase_remaining_seconds";
    private static final String KEY_FOCUS_REMAINING = "focus_remaining_seconds";
    private static final String KEY_SHORT_BREAK_REMAINING = "short_break_remaining_seconds";
    private static final String KEY_LONG_BREAK_REMAINING = "long_break_remaining_seconds";
    private static final String KEY_COMPLETED_BLOCKS = "completed_focus_blocks";
    private static final String KEY_COMPLETED_SHORT_BREAKS = "completed_short_breaks";
    private static final String KEY_COMPLETED_LONG_BREAKS = "completed_long_breaks";
    private static final String KEY_LINKED_ASSIGNMENT_ID = "linked_assignment_id";
    private static final String KEY_SAVED_AT = "saved_at_ms";

    public static final class Snapshot {
        public final long sessionId;
        public final StudyRules.PomodoroPhase phase;
        public final int focusRemainingSeconds;
        public final int shortBreakRemainingSeconds;
        public final int longBreakRemainingSeconds;
        public final int completedFocusBlocks;
        public final int completedShortBreaks;
        public final int completedLongBreaks;
        public final long linkedAssignmentId;

        Snapshot(
                long sessionId,
                StudyRules.PomodoroPhase phase,
                int focusRemainingSeconds,
                int shortBreakRemainingSeconds,
                int longBreakRemainingSeconds,
                int completedFocusBlocks,
                int completedShortBreaks,
                int completedLongBreaks,
                long linkedAssignmentId) {
            this.sessionId = sessionId;
            this.phase = phase;
            this.focusRemainingSeconds = focusRemainingSeconds;
            this.shortBreakRemainingSeconds = shortBreakRemainingSeconds;
            this.longBreakRemainingSeconds = longBreakRemainingSeconds;
            this.completedFocusBlocks = completedFocusBlocks;
            this.completedShortBreaks = completedShortBreaks;
            this.completedLongBreaks = completedLongBreaks;
            this.linkedAssignmentId = linkedAssignmentId;
        }
    }

    private final SharedPreferences prefs;

    public StudyRuntimeCheckpoint(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void save(
            long sessionId,
            StudyRules.PomodoroPhase phase,
            int focusRemainingSeconds,
            int shortBreakRemainingSeconds,
            int longBreakRemainingSeconds,
            int completedFocusBlocks,
            int completedShortBreaks,
            int completedLongBreaks) {
        save(
                sessionId,
                phase,
                focusRemainingSeconds,
                shortBreakRemainingSeconds,
                longBreakRemainingSeconds,
                completedFocusBlocks,
                completedShortBreaks,
                completedLongBreaks,
                0L);
    }

    public void save(
            long sessionId,
            StudyRules.PomodoroPhase phase,
            int focusRemainingSeconds,
            int shortBreakRemainingSeconds,
            int longBreakRemainingSeconds,
            int completedFocusBlocks,
            int completedShortBreaks,
            int completedLongBreaks,
            long linkedAssignmentId) {
        int activeRemaining = phase == StudyRules.PomodoroPhase.SHORT_BREAK
                ? shortBreakRemainingSeconds
                : (phase == StudyRules.PomodoroPhase.LONG_BREAK
                        ? longBreakRemainingSeconds
                        : focusRemainingSeconds);
        prefs.edit()
                .putLong(KEY_SESSION_ID, sessionId)
                .putString(KEY_PHASE, phase.name())
                .putInt(KEY_PHASE_REMAINING, Math.max(0, activeRemaining))
                .putInt(KEY_FOCUS_REMAINING, Math.max(0, focusRemainingSeconds))
                .putInt(KEY_SHORT_BREAK_REMAINING, Math.max(0, shortBreakRemainingSeconds))
                .putInt(KEY_LONG_BREAK_REMAINING, Math.max(0, longBreakRemainingSeconds))
                .putInt(KEY_COMPLETED_BLOCKS, Math.max(0, completedFocusBlocks))
                .putInt(KEY_COMPLETED_SHORT_BREAKS, Math.max(0, completedShortBreaks))
                .putInt(KEY_COMPLETED_LONG_BREAKS, Math.max(0, completedLongBreaks))
                .putLong(KEY_LINKED_ASSIGNMENT_ID, Math.max(0L, linkedAssignmentId))
                .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                .apply();
    }

    public Snapshot loadForSession(
            long sessionId,
            int defaultFocusSeconds,
            int defaultShortBreakSeconds,
            int defaultLongBreakSeconds) {
        long storedId = prefs.getLong(KEY_SESSION_ID, -1L);
        if (storedId != sessionId) {
            return null;
        }
        String phaseName = prefs.getString(KEY_PHASE, StudyRules.PomodoroPhase.FOCUS.name());
        StudyRules.PomodoroPhase phase;
        try {
            phase = StudyRules.PomodoroPhase.valueOf(phaseName);
        } catch (IllegalArgumentException ignored) {
            phase = StudyRules.PomodoroPhase.FOCUS;
        }
        int legacyRemaining = Math.max(0, prefs.getInt(KEY_PHASE_REMAINING, 0));
        int focusRem = prefs.contains(KEY_FOCUS_REMAINING)
                ? Math.max(0, prefs.getInt(KEY_FOCUS_REMAINING, defaultFocusSeconds))
                : (phase == StudyRules.PomodoroPhase.FOCUS && legacyRemaining > 0
                        ? legacyRemaining : defaultFocusSeconds);
        int shortRem = prefs.contains(KEY_SHORT_BREAK_REMAINING)
                ? Math.max(0, prefs.getInt(KEY_SHORT_BREAK_REMAINING, defaultShortBreakSeconds))
                : (phase == StudyRules.PomodoroPhase.SHORT_BREAK && legacyRemaining > 0
                        ? legacyRemaining : defaultShortBreakSeconds);
        int longRem = prefs.contains(KEY_LONG_BREAK_REMAINING)
                ? Math.max(0, prefs.getInt(KEY_LONG_BREAK_REMAINING, defaultLongBreakSeconds))
                : (phase == StudyRules.PomodoroPhase.LONG_BREAK && legacyRemaining > 0
                        ? legacyRemaining : defaultLongBreakSeconds);

        int blocks = Math.max(0, prefs.getInt(KEY_COMPLETED_BLOCKS, 0));
        int shortBreaks = Math.max(0, prefs.getInt(KEY_COMPLETED_SHORT_BREAKS, 0));
        int longBreaks = Math.max(0, prefs.getInt(KEY_COMPLETED_LONG_BREAKS, 0));
        long linkedId = Math.max(0L, prefs.getLong(KEY_LINKED_ASSIGNMENT_ID, 0L));
        return new Snapshot(
                sessionId, phase, focusRem, shortRem, longRem, blocks, shortBreaks, longBreaks, linkedId);
    }

    public void clear() {
        prefs.edit().clear().apply();
    }
}
