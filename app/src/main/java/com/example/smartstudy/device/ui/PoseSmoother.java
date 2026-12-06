package com.example.smartstudy.device.ui;

/** Smooths only the illustration, never the sensor readings or AI classification. */
public final class PoseSmoother {
    private static final double RESPONSE_SECONDS = 0.060;
    private static final float SETTLED_DEGREES = 0.02f;
    private float displayedAngle, targetAngle;
    private boolean hasData;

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

    public void advance(double elapsedSeconds) {
        if (!hasData || !Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0) return;
        double fraction = -Math.expm1(-elapsedSeconds / RESPONSE_SECONDS);
        displayedAngle += (float) ((targetAngle - displayedAngle) * fraction);
        if (isSettled()) displayedAngle = targetAngle;
    }

    public float angle() { return displayedAngle; }

    public boolean isSettled() {
        return Math.abs(targetAngle - displayedAngle) < SETTLED_DEGREES;
    }
}
