package com.example.smartstudy.study.data;

import java.util.Locale;

/** Quy tắc nghiệp vụ thuần Java cho phiên học, Pomodoro và cài đặt thời lượng. */
public final class StudyRules {
    public static final int MIN_FOCUS_MINUTES = 1;
    public static final int MAX_FOCUS_MINUTES = 240;
    public static final int MIN_SHORT_BREAK_MINUTES = 1;
    public static final int MAX_SHORT_BREAK_MINUTES = 60;
    public static final int MIN_LONG_BREAK_MINUTES = 1;
    public static final int MAX_LONG_BREAK_MINUTES = 120;
    public static final int MIN_CYCLES_BEFORE_LONG_BREAK = 1;
    public static final int MAX_CYCLES_BEFORE_LONG_BREAK = 12;
    public static final int MIN_DAILY_GOAL_MINUTES = 1;
    public static final int MAX_DAILY_GOAL_MINUTES = 1440;
    public static final int MAX_PLANNED_FOCUS_SECONDS = 1440 * 60;
    public static final long SUBJECT_GENERAL_UNSPECIFIED = 0L;

    public enum PomodoroPhase {
        FOCUS,
        SHORT_BREAK,
        LONG_BREAK
    }

    public static final class TimerAdvanceResult {
        public final PomodoroPhase nextPhase;
        public final int nextPhaseRemainingSeconds;
        public final int addedFocusSeconds;
        public final int completedFocusBlocks;
        public final boolean phaseTransitioned;

        public TimerAdvanceResult(
                PomodoroPhase nextPhase,
                int nextPhaseRemainingSeconds,
                int addedFocusSeconds,
                int completedFocusBlocks,
                boolean phaseTransitioned) {
            this.nextPhase = nextPhase;
            this.nextPhaseRemainingSeconds = nextPhaseRemainingSeconds;
            this.addedFocusSeconds = addedFocusSeconds;
            this.completedFocusBlocks = completedFocusBlocks;
            this.phaseTransitioned = phaseTransitioned;
        }
    }

    private StudyRules() {
    }

    public static void validateSettings(
            int focusMinutes,
            int shortBreakMinutes,
            int longBreakMinutes,
            int cyclesBeforeLongBreak,
            int dailyGoalMinutes) {
        if (focusMinutes < MIN_FOCUS_MINUTES || focusMinutes > MAX_FOCUS_MINUTES) {
            throw new IllegalArgumentException("Thời gian học phải từ 1 đến 240 phút.");
        }
        if (shortBreakMinutes < MIN_SHORT_BREAK_MINUTES || shortBreakMinutes > MAX_SHORT_BREAK_MINUTES) {
            throw new IllegalArgumentException("Thời gian nghỉ ngắn phải từ 1 đến 60 phút.");
        }
        if (longBreakMinutes < MIN_LONG_BREAK_MINUTES || longBreakMinutes > MAX_LONG_BREAK_MINUTES) {
            throw new IllegalArgumentException("Thời gian nghỉ dài phải từ 1 đến 120 phút.");
        }
        if (cyclesBeforeLongBreak < MIN_CYCLES_BEFORE_LONG_BREAK
                || cyclesBeforeLongBreak > MAX_CYCLES_BEFORE_LONG_BREAK) {
            throw new IllegalArgumentException("Số chu kỳ trước nghỉ dài phải từ 1 đến 12.");
        }
        if (dailyGoalMinutes < MIN_DAILY_GOAL_MINUTES || dailyGoalMinutes > MAX_DAILY_GOAL_MINUTES) {
            throw new IllegalArgumentException("Mục tiêu hằng ngày phải từ 1 đến 1440 phút.");
        }
    }

    public static String normalizeGoal(String goal) {
        if (goal == null) {
            return null;
        }
        String trimmed = goal.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String normalizeMode(String mode) {
        if (StudySession.MODE_POMODORO.equals(mode) || StudySession.MODE_FREE.equals(mode)) {
            return mode;
        }
        throw new IllegalArgumentException("Chế độ học không hợp lệ.");
    }

    public static void validateStartInput(long subjectId, String mode, int plannedFocusSeconds) {
        if (subjectId < 0) {
            throw new IllegalArgumentException("Môn học không hợp lệ.");
        }
        normalizeMode(mode);
        if (plannedFocusSeconds <= 0 || plannedFocusSeconds > MAX_PLANNED_FOCUS_SECONDS) {
            throw new IllegalArgumentException("Thời lượng mục tiêu phải từ 1 đến 1440 phút.");
        }
    }

    public static void validatePostureBounds(
            Long deviceId, int focusSeconds, int trackedSeconds, int correctSeconds) {
        if (focusSeconds < 0 || trackedSeconds < 0 || correctSeconds < 0) {
            throw new IllegalArgumentException("Thời lượng phiên học không được âm.");
        }
        if (deviceId == null && trackedSeconds != 0) {
            throw new IllegalArgumentException("Chưa có đai kết nối nên tracked_seconds phải bằng 0.");
        }
        if (correctSeconds > trackedSeconds || trackedSeconds > focusSeconds) {
            throw new IllegalArgumentException(
                    "Vi phạm ràng buộc correct_seconds <= tracked_seconds <= focus_seconds.");
        }
    }

    public static PomodoroPhase nextPhaseAfterFocus(
            int completedFocusBlocksAfterThis, int cyclesBeforeLongBreak) {
        int safeCycles = Math.max(1, cyclesBeforeLongBreak);
        return (completedFocusBlocksAfterThis > 0 && completedFocusBlocksAfterThis % safeCycles == 0)
                ? PomodoroPhase.LONG_BREAK
                : PomodoroPhase.SHORT_BREAK;
    }

    public static int blockDurationSeconds(
            PomodoroPhase phase,
            int focusBlockSeconds,
            int shortBreakSeconds,
            int longBreakSeconds) {
        switch (phase) {
            case SHORT_BREAK:
                return Math.max(1, shortBreakSeconds);
            case LONG_BREAK:
                return Math.max(1, longBreakSeconds);
            case FOCUS:
            default:
                return Math.max(1, focusBlockSeconds);
        }
    }

    /**
     * Tiến bộ đếm Pomodoro theo số giây thực tế đã trôi qua.
     * Chỉ cộng vào addedFocusSeconds khi đang ở pha FOCUS; pha nghỉ không cộng vào focus_seconds.
     */
    public static TimerAdvanceResult advancePomodoro(
            PomodoroPhase currentPhase,
            int currentPhaseRemainingSeconds,
            int completedFocusBlocks,
            int elapsedSeconds,
            int focusBlockSeconds,
            int shortBreakSeconds,
            int longBreakSeconds,
            int cyclesBeforeLongBreak) {
        PomodoroPhase phase = currentPhase == null ? PomodoroPhase.FOCUS : currentPhase;
        int remaining = Math.max(0, currentPhaseRemainingSeconds);
        int blocks = Math.max(0, completedFocusBlocks);
        int stepLeft = Math.max(0, elapsedSeconds);
        int addedFocus = 0;
        boolean transitioned = false;

        if (remaining == 0 && stepLeft > 0) {
            remaining = blockDurationSeconds(phase, focusBlockSeconds, shortBreakSeconds, longBreakSeconds);
        }

        while (stepLeft > 0) {
            if (stepLeft < remaining) {
                remaining -= stepLeft;
                if (phase == PomodoroPhase.FOCUS) {
                    addedFocus += stepLeft;
                }
                stepLeft = 0;
            } else {
                int consumed = remaining;
                stepLeft -= consumed;
                if (phase == PomodoroPhase.FOCUS) {
                    addedFocus += consumed;
                    blocks++;
                    phase = nextPhaseAfterFocus(blocks, cyclesBeforeLongBreak);
                } else {
                    phase = PomodoroPhase.FOCUS;
                }
                remaining = blockDurationSeconds(phase, focusBlockSeconds, shortBreakSeconds, longBreakSeconds);
                transitioned = true;
            }
        }

        return new TimerAdvanceResult(phase, remaining, addedFocus, blocks, transitioned);
    }

    public static TimerAdvanceResult skipBreak(int focusBlockSeconds, int completedFocusBlocks) {
        return new TimerAdvanceResult(
                PomodoroPhase.FOCUS,
                Math.max(1, focusBlockSeconds),
                0,
                Math.max(0, completedFocusBlocks),
                true);
    }

    public static String formatClock(int totalSeconds) {
        int safe = Math.max(0, totalSeconds);
        int hours = safe / 3600;
        int minutes = (safe % 3600) / 60;
        int seconds = safe % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    public static String formatDurationMinutes(int totalSeconds) {
        int safe = Math.max(0, totalSeconds);
        int minutes = safe / 60;
        int seconds = safe % 60;
        if (minutes == 0 && seconds > 0) {
            return seconds + " giây";
        }
        if (minutes < 60) {
            return minutes + " phút";
        }
        int hours = minutes / 60;
        int remMinutes = minutes % 60;
        if (remMinutes == 0) {
            return hours + " giờ";
        }
        return hours + "g " + remMinutes + "p";
    }

    public static int progressPercent(int currentSeconds, int targetSeconds) {
        if (targetSeconds <= 0 || currentSeconds <= 0) {
            return 0;
        }
        return Math.min(100, (int) Math.round(100.0 * currentSeconds / targetSeconds));
    }
}
