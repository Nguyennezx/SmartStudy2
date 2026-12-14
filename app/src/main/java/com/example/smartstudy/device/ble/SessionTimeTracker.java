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

        // Tính phần trăm thời gian ngồi đúng (0..100), trả về -1 nếu chưa có dữ liệu đo.
        public int goodPercent() {
            if (trackedMs <= 0L) return -1;
            return Math.max(0, Math.min(100, Math.round(100f * goodMs / (float) trackedMs)));
        }

        // Tính thời gian còn lại (ms) tới mốc nhắc đứng dậy vươn vai 45 phút.
        public long remainingToReminderMs() {
            return Math.max(0L, REMINDER_INTERVAL_MS - sedentaryMs);
        }

        // Tính phần trăm tiến độ (0..100) của thanh đếm ngược 45 phút ngồi liên tục.
        public int reminderProgressPercent() {
            if (sedentaryMs <= 0L) return 0;
            return Math.max(0, Math.min(100,
                    Math.round(100f * sedentaryMs / (float) REMINDER_INTERVAL_MS)));
        }

        // Định dạng mili-giây thành chuỗi đồng hồ "MM:SS" hoặc "H:MM:SS".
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

    // Cập nhật bộ đếm thời gian phiên (đúng/sai, cúi/nghiêng, ngồi lâu 45p, số lần cảnh báo) theo từng gói đo.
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

    // Tạm dừng cộng dồn thời gian khi mất tín hiệu hoặc lỗi cảm biến.
    public Snapshot onPauseOrError() {
        lastSampleMonotonicMs = -1L;
        movingSinceMonotonicMs = -1L;
        lastAlertActive = false;
        pausedByMotion = false;
        return snapshot();
    }

    // Ghi nhận mốc giờ vừa hiệu chuẩn 0° thành công.
    public Snapshot onCalibrated(long wallTimeMs) {
        calibratedAtWallMs = wallTimeMs;
        return snapshot();
    }

    // Xóa mốc giờ hiệu chuẩn khi người dùng gửi lệnh Reset (r).
    public Snapshot onCalibrationCleared() {
        calibratedAtWallMs = 0L;
        lastAlertActive = false;
        return snapshot();
    }

    // Ghi nhận thời điểm vừa nhắc đứng dậy và đặt lại bộ đếm 45 phút về 0.
    public Snapshot onReminder(long wallTimeMs) {
        lastReminderAtWallMs = wallTimeMs;
        sedentaryMs = 0L;
        return snapshot();
    }

    // Đặt lại các chỉ số phiên đo về 0 nhưng vẫn giữ nguyên mốc giờ hiệu chuẩn.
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
