package com.example.smartstudy.device.ui;

/** Smooths only the illustration, never the sensor readings or AI classification. */
public final class PoseSmoother {
    private static final double RESPONSE_SECONDS = 0.060;
    private static final float SETTLED_DEGREES = 0.02f;
    private float displayedAngle, targetAngle;
    private boolean hasData;

    // Đặt góc mục tiêu mới cho bộ làm mượt hình vẽ (reset về 0 nếu mất dữ liệu).
    public void setTarget(float angle, boolean available) {
        if (!available || !Float.isFinite(angle)) {
            hasData = false;
            displayedAngle = targetAngle = 0;
            return;
        }
        targetAngle = angle;
        if (!hasData) displayedAngle = angle;
        hasData = true;
    }

    // Dịch dần góc hiển thị về phía góc mục tiêu theo hàm mũ mượt mà dựa trên thời gian giữa 2 khung hình.
    public void advance(double elapsedSeconds) {
        if (!hasData || !Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0) return;
        double fraction = -Math.expm1(-elapsedSeconds / RESPONSE_SECONDS);
        displayedAngle += (float) ((targetAngle - displayedAngle) * fraction);
        if (isSettled()) displayedAngle = targetAngle;
    }

    // Trả về góc hiện tại đã được làm mượt để Canvas vẽ.
    public float angle() { return displayedAngle; }

    // Trả về true khi góc hiển thị đã gần như chạm tới góc mục tiêu (có thể dừng vòng lặp vẽ tiết kiệm pin).
    public boolean isSettled() {
        return Math.abs(targetAngle - displayedAngle) < SETTLED_DEGREES;
    }
}
