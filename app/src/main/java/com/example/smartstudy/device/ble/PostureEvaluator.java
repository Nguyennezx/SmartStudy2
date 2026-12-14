package com.example.smartstudy.device.ble;

/**
 * Mirrors firmware posture thresholds and 4-second continuous bad-posture alert timing.
 */
public final class PostureEvaluator {
    public static final long ALERT_DELAY_MS = 4_000L;

    public enum Category {
        NO_DATA,
        SENSOR_ERROR,
        MOVING,
        UPRIGHT,
        STRAIGHT_LEAN,
        RECLINING,
        FORWARD_SLOUCH,
        LEAN_LEFT,
        LEAN_RIGHT,
        UNKNOWN
    }

    public static final class Result {
        public final Category category;
        public final boolean badPosture;
        public final boolean alertActive;
        public final long badDurationMs;

        public Result(Category category, boolean badPosture, boolean alertActive, long badDurationMs) {
            this.category = category;
            this.badPosture = badPosture;
            this.alertActive = alertActive;
            this.badDurationMs = badDurationMs;
        }

        public static Result empty() {
            return new Result(Category.NO_DATA, false, false, 0L);
        }

        public static Result sensorError() {
            return new Result(Category.SENSOR_ERROR, false, false, 0L);
        }

        public boolean assessing() {
            return category == Category.UPRIGHT
                    || category == Category.STRAIGHT_LEAN
                    || category == Category.RECLINING
                    || category == Category.FORWARD_SLOUCH
                    || category == Category.LEAN_LEFT
                    || category == Category.LEAN_RIGHT;
        }
    }

    private long badSinceMs = -1L;

    // Phân loại tư thế từ 1 mẫu đo: kiểm tra miễn trừ (cúi thẳng lưng, ngả sau) trước, sau đó kiểm tra các ngưỡng tư thế xấu.
    public static Category classify(PostureSample sample) {
        if (sample == null) return Category.NO_DATA;
        if (sample.moving) return Category.MOVING;

        float pitch1 = sample.upperPitch;
        float pitch2 = sample.lowerPitch;
        float roll1 = sample.upperRoll;
        float spineBend = sample.spineBend();

        // 1. Exempt: straight-back forward lean (Nghiêng cả thân - Lưng thẳng).
        boolean straightLean = pitch1 >= 12f && pitch1 <= 40f
                && pitch2 >= 6f
                && Math.abs(spineBend) < 6f
                && Math.abs(roll1) < 7.5f;
        if (straightLean) return Category.STRAIGHT_LEAN;

        // 2. Exempt: reclining backward without excessive lateral roll.
        boolean reclining = pitch1 <= -6f && Math.abs(roll1) < 10f;
        if (reclining) return Category.RECLINING;

        // 3. Bad posture rules (outside the two exemptions above).
        boolean forwardRule = pitch1 >= 12f || (pitch1 >= 8f && spineBend >= 6f);
        boolean rollRule = Math.abs(roll1) >= 10f;
        boolean aiBadRule = sample.confidence >= 70f && sample.isBadAiLabel();
        if (forwardRule || rollRule || aiBadRule) {
            if (rollRule && !forwardRule) {
                return roll1 > 0f ? Category.LEAN_LEFT : Category.LEAN_RIGHT;
            }
            if (forwardRule) {
                return Category.FORWARD_SLOUCH;
            }
            if (PostureSample.LABEL_LEFT.equals(sample.label)) return Category.LEAN_LEFT;
            if (PostureSample.LABEL_RIGHT.equals(sample.label)) return Category.LEAN_RIGHT;
            return Category.FORWARD_SLOUCH;
        }

        // 4. Non-bad posture.
        if (PostureSample.LABEL_RECLINE.equals(sample.label)) return Category.RECLINING;
        if (!sample.knownLabel()) return Category.UNKNOWN;
        return Category.UPRIGHT;
    }

    // Kiểm tra nhóm tư thế có thuộc loại cần cảnh báo (cúi gù, nghiêng trái, nghiêng phải) hay không.
    public static boolean isBadCategory(Category category) {
        return category == Category.FORWARD_SLOUCH
                || category == Category.LEAN_LEFT
                || category == Category.LEAN_RIGHT;
    }

    // Đánh giá tư thế kèm bộ đếm thời gian liên tục: chỉ bật cảnh báo (alertActive) khi ngồi sai >= 4 giây.
    public Result evaluate(PostureSample sample, boolean sensorError, long nowMs) {
        if (sensorError) {
            reset();
            return Result.sensorError();
        }
        if (sample == null) {
            reset();
            return Result.empty();
        }
        Category category = classify(sample);
        if (!isBadCategory(category)) {
            reset();
            return new Result(category, false, false, 0L);
        }
        if (badSinceMs < 0L) {
            badSinceMs = nowMs;
        }
        long elapsed = Math.max(0L, nowMs - badSinceMs);
        return new Result(category, true, elapsed >= ALERT_DELAY_MS, elapsed);
    }

    // Xóa mốc thời gian bắt đầu ngồi sai (khi người dùng ngồi thẳng lại hoặc tạm dừng).
    public void reset() {
        badSinceMs = -1L;
    }
}
