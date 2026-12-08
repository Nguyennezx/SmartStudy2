package com.example.smartstudy.device.ble;

import java.util.Locale;

/**
 * Tracks live wearing session duration, good/bad posture time (including breakdown by
 * forward/left/right), alert count, 45-minute stretch milestone, and calibration timestamp.
 */
public final class SessionTimeTracker {
    public static final long REMINDER_INTERVAL_MS = 45L * 60L * 1000L;
    private static final long MAX_TICK_DELTA_MS = 2_000L;
    private static final long MOVING_RESET_MS = 5_000L;

    public static final class Snapshot {
        public final long startedAtWallMs;
        public final long trackedMs;
        public final long goodMs;
        public final long badMs;
        public final long forwardMs;
        public final long leftMs;
        public final long rightMs;
        public final long sedentaryMs;
        public final int alertCount;
        public final long calibratedAtWallMs;
        public final long lastReminderAtWallMs;
        public final boolean pausedByMotion;

        public Snapshot(long startedAtWallMs, long trackedMs, long goodMs, long badMs,
                        long forwardMs, long leftMs, long rightMs, long sedentaryMs,
                        int alertCount, long calibratedAtWallMs, long lastReminderAtWallMs,
                        boolean pausedByMotion) {
            this.startedAtWallMs = startedAtWallMs;
            this.trackedMs = trackedMs;
            this.goodMs = goodMs;
            this.badMs = badMs;
            this.forwardMs = forwardMs;
            this.leftMs = leftMs;
            this.rightMs = rightMs;
            this.sedentaryMs = sedentaryMs;
            this.alertCount = alertCount;
            this.calibratedAtWallMs = calibratedAtWallMs;
            this.lastReminderAtWallMs = lastReminderAtWallMs;
            this.pausedByMotion = pausedByMotion;
        }

        public static Snapshot empty() {
            return new Snapshot(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0, 0L, 0L, false);
        }

        /** Returns 0..100 when trackedMs > 0, or -1 if no tracked posture time yet. */
        public int goodPercent() {
            if (trackedMs <= 0L) return -1;
            return Math.max(0, Math.min(100, Math.round(100f * goodMs / (float) trackedMs)));
        }

        public long remainingToReminderMs() {
            return Math.max(0L, REMINDER_INTERVAL_MS - sedentaryMs);
        }

        public int reminderProgressPercent() {
            if (sedentaryMs <= 0L) return 0;
            return Math.max(0, Math.min(100,
                    Math.round(100f * sedentaryMs / (float) REMINDER_INTERVAL_MS)));
        }

        public static String formatDuration(long ms) {
            long totalSeconds = Math.max(0L, ms / 1000L);
            long hours = totalSeconds / 3600L;
            long minutes = (totalSeconds % 3600L) / 60L;
            long seconds = totalSeconds % 60L;
            if (hours > 0L) {
                return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
            }
            return String.format(Locale.US, "%02d:%02d", minutes, seconds);
        }
    }

    private long startedAtWallMs;
    private long trackedMs;
    private long goodMs;
    private long badMs;
    private long forwardMs;
    private long leftMs;
    private long rightMs;
    private long sedentaryMs;
    private int alertCount;
    private long calibratedAtWallMs;
    private long lastReminderAtWallMs;
    private long lastSampleMonotonicMs = -1L;
    private long movingSinceMonotonicMs = -1L;
    private boolean lastAlertActive;
    private boolean pausedByMotion;

    public Snapshot onSample(PostureEvaluator.Result evaluation, long nowMonotonicMs) {
        return onSample(evaluation, nowMonotonicMs, System.currentTimeMillis());
    }

    public Snapshot onSample(PostureEvaluator.Result evaluation, long nowMonotonicMs, long nowWallMs) {
        if (evaluation == null || !evaluation.assessing()) {
            boolean moving = evaluation != null && evaluation.category == PostureEvaluator.Category.MOVING;
            pausedByMotion = moving;
            if (moving) {
                if (movingSinceMonotonicMs < 0L) {
                    movingSinceMonotonicMs = nowMonotonicMs;
                } else if (nowMonotonicMs - movingSinceMonotonicMs >= MOVING_RESET_MS) {
                    // User stood up / moved actively for >= 5s -> reset continuous sitting timer.
                    sedentaryMs = 0L;
                }
            } else {
                movingSinceMonotonicMs = -1L;
            }
            lastSampleMonotonicMs = -1L;
            lastAlertActive = false;
            return snapshot();
        }

        if (startedAtWallMs <= 0L) {
            startedAtWallMs = nowWallMs;
        }
        pausedByMotion = false;
        movingSinceMonotonicMs = -1L;
        if (lastSampleMonotonicMs >= 0L && nowMonotonicMs >= lastSampleMonotonicMs) {
            long delta = Math.min(MAX_TICK_DELTA_MS, nowMonotonicMs - lastSampleMonotonicMs);
            if (delta > 0L) {
                trackedMs += delta;
                sedentaryMs += delta;
                if (evaluation.badPosture) {
                    badMs += delta;
                    if (evaluation.category == PostureEvaluator.Category.LEAN_LEFT) {
                        leftMs += delta;
                    } else if (evaluation.category == PostureEvaluator.Category.LEAN_RIGHT) {
                        rightMs += delta;
                    } else {
                        forwardMs += delta;
                    }
                } else {
                    goodMs += delta;
                }
            }
        }
        lastSampleMonotonicMs = nowMonotonicMs;

        if (evaluation.alertActive && !lastAlertActive) {
            alertCount++;
        }
        lastAlertActive = evaluation.alertActive;
        return snapshot();
    }

    public Snapshot onPauseOrError() {
        lastSampleMonotonicMs = -1L;
        movingSinceMonotonicMs = -1L;
        lastAlertActive = false;
        pausedByMotion = false;
        return snapshot();
    }

    public Snapshot onCalibrated(long wallTimeMs) {
        calibratedAtWallMs = wallTimeMs;
        return snapshot();
    }

    public Snapshot onCalibrationCleared() {
        calibratedAtWallMs = 0L;
        lastAlertActive = false;
        return snapshot();
    }

    public Snapshot onReminder(long wallTimeMs) {
        lastReminderAtWallMs = wallTimeMs;
        sedentaryMs = 0L;
        return snapshot();
    }

    /** Resets session counters while preserving the last calibration timestamp. */
    public Snapshot resetSession() {
        startedAtWallMs = 0L;
        trackedMs = 0L;
        goodMs = 0L;
        badMs = 0L;
        forwardMs = 0L;
        leftMs = 0L;
        rightMs = 0L;
        sedentaryMs = 0L;
        alertCount = 0;
        lastReminderAtWallMs = 0L;
        lastSampleMonotonicMs = -1L;
        movingSinceMonotonicMs = -1L;
        lastAlertActive = false;
        pausedByMotion = false;
        return snapshot();
    }

    /** Full reset when BLE disconnects. */
    public Snapshot resetAll() {
        calibratedAtWallMs = 0L;
        return resetSession();
    }

    public Snapshot snapshot() {
        return new Snapshot(startedAtWallMs, trackedMs, goodMs, badMs,
                forwardMs, leftMs, rightMs, sedentaryMs, alertCount,
                calibratedAtWallMs, lastReminderAtWallMs, pausedByMotion);
    }
}
