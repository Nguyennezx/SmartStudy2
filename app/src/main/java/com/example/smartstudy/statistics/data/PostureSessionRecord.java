package com.example.smartstudy.statistics.data;

/** One persisted posture tracking session recorded from SmartStudy-BLE. */
public final class PostureSessionRecord {
    public final long id;
    public final String dayKey; // YYYY-MM-DD (local date)
    public final long startedAtMs;
    public final long endedAtMs;
    public final long trackedSeconds;
    public final long goodSeconds;
    public final long badSeconds;
    public final long forwardSeconds;
    public final long leftSeconds;
    public final long rightSeconds;
    public final int alertCount;
    public final String deviceName;

    public PostureSessionRecord(
            long id,
            String dayKey,
            long startedAtMs,
            long endedAtMs,
            long trackedSeconds,
            long goodSeconds,
            long badSeconds,
            long forwardSeconds,
            long leftSeconds,
            long rightSeconds,
            int alertCount,
            String deviceName) {
        this.id = id;
        this.dayKey = dayKey;
        this.startedAtMs = startedAtMs;
        this.endedAtMs = endedAtMs;
        this.trackedSeconds = trackedSeconds;
        this.goodSeconds = goodSeconds;
        this.badSeconds = badSeconds;
        this.forwardSeconds = forwardSeconds;
        this.leftSeconds = leftSeconds;
        this.rightSeconds = rightSeconds;
        this.alertCount = alertCount;
        this.deviceName = deviceName;
    }

    // Tính phần trăm tư thế ổn định của phiên đo (0..100), trả về -1 nếu chưa có thời gian theo dõi.
    public int stablePercent() {
        if (trackedSeconds <= 0L) return -1;
        return Math.max(0, Math.min(100, Math.round(100f * goodSeconds / (float) trackedSeconds)));
    }
}
