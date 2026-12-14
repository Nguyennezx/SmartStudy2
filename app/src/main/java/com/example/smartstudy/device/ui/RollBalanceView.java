package com.example.smartstudy.device.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Horizontal left/right balance bar for upper-back roll (roll1).
 * Firmware sign convention: + tilts Left, - tilts Right; bad threshold is |roll1| >= 10°.
 */
public class RollBalanceView extends View {
    public static final float MAX_DISPLAY_DEG = 25f;
    public static final float SAFE_LIMIT_DEG = 10f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF safeRect = new RectF();
    private final PoseSmoother smoother = new PoseSmoother();
    private float targetRoll;
    private boolean hasData;
    private boolean assessing;
    private long lastFrameNanos;

    public RollBalanceView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float sp = getResources().getDisplayMetrics().scaledDensity;
        textPaint.setTextSize(11f * sp);
        textPaint.setColor(0xFF5D6A89);
    }

    // Quy đổi góc nghiêng ngang (-25°..+25°) sang vị trí trục ngang [-1..+1] (+ nghiêng Trái sang trái, - nghiêng Phải sang phải).
    public static float computeNormalizedPosition(float rollDegrees) {
        float clamped = Math.max(-MAX_DISPLAY_DEG, Math.min(MAX_DISPLAY_DEG, rollDegrees));
        return -clamped / MAX_DISPLAY_DEG;
    }

    // Cập nhật góc nghiêng ngang mới và kích hoạt bộ làm mượt để di chuyển chấm tròn trên thanh cân bằng.
    public void setRoll(float rollDegrees, boolean hasData, boolean assessing) {
        boolean resolvedAssessing = hasData && assessing;
        if (this.targetRoll == rollDegrees && this.hasData == hasData
                && this.assessing == resolvedAssessing) return;
        boolean wasSettled = smoother.isSettled();
        this.targetRoll = rollDegrees;
        this.hasData = hasData;
        this.assessing = resolvedAssessing;
        smoother.setTarget(rollDegrees, hasData);
        if (wasSettled || !hasData) lastFrameNanos = 0L;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int desiredHeight = Math.round(46f * density);
        int width = resolveSize(Math.round(280f * density), widthMeasureSpec);
        int height = resolveSize(desiredHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        lastFrameNanos = 0L;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        lastFrameNanos = 0L;
    }

    // Vẽ thanh ngang, vùng an toàn ±10°, chấm tròn chỉ thị và nhãn góc Trái/Phải trên Canvas.
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.nanoTime();
        if (lastFrameNanos != 0L) smoother.advance((now - lastFrameNanos) / 1_000_000_000.0);
        lastFrameNanos = now;

        float density = getResources().getDisplayMetrics().density;
        float padH = 12f * density;
        float width = getWidth();
        float trackLeft = padH;
        float trackRight = Math.max(trackLeft + 40f * density, width - padH);
        float trackWidth = trackRight - trackLeft;
        float centerX = (trackLeft + trackRight) / 2f;
        float trackY = 14f * density;
        float trackHeight = 8f * density;
        float radius = trackHeight / 2f;

        // Outer track
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFDCE5F7);
        trackRect.set(trackLeft, trackY - radius, trackRight, trackY + radius);
        canvas.drawRoundRect(trackRect, radius, radius, paint);

        // Safe zone (-10°..+10°)
        float safeHalf = (SAFE_LIMIT_DEG / MAX_DISPLAY_DEG) * (trackWidth / 2f);
        paint.setColor(0xFFC8EDE2);
        safeRect.set(centerX - safeHalf, trackY - radius, centerX + safeHalf, trackY + radius);
        canvas.drawRoundRect(safeRect, radius, radius, paint);

        // Center 0° tick and ±10° threshold ticks
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density);
        paint.setColor(0xFF91A4C6);
        canvas.drawLine(centerX, trackY - 7f * density, centerX, trackY + 7f * density, paint);
        paint.setColor(0xFF77BEA9);
        canvas.drawLine(centerX - safeHalf, trackY - 5f * density, centerX - safeHalf, trackY + 5f * density, paint);
        canvas.drawLine(centerX + safeHalf, trackY - 5f * density, centerX + safeHalf, trackY + 5f * density, paint);

        // Indicator dot
        float displayedRoll = hasData ? smoother.angle() : 0f;
        float norm = computeNormalizedPosition(displayedRoll);
        float indicatorX = centerX + norm * (trackWidth / 2f - 6f * density);
        int dotColor;
        if (!hasData || !assessing) {
            dotColor = 0xFF8C97B2;
        } else if (Math.abs(targetRoll) >= SAFE_LIMIT_DEG) {
            dotColor = 0xFFD97706;
        } else {
            dotColor = 0xFF267B69;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(indicatorX, trackY, 8f * density, paint);
        paint.setColor(dotColor);
        canvas.drawCircle(indicatorX, trackY, 6f * density, paint);

        // Labels: Trái | value | Phải
        float labelY = 38f * density;
        textPaint.setFakeBoldText(false);
        textPaint.setColor(0xFF68728F);
        textPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("Trái (+)", trackLeft, labelY, textPaint);

        textPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("Phải (−)", trackRight, labelY, textPaint);

        textPaint.setFakeBoldText(true);
        textPaint.setColor(hasData ? dotColor : 0xFF68728F);
        textPaint.setTextAlign(Paint.Align.CENTER);
        String centerLabel;
        if (!hasData) {
            centerLabel = "Nghiêng ngang: —°";
        } else if (Math.abs(targetRoll) < 1.0f) {
            centerLabel = String.format(Locale.getDefault(), "Cân bằng (%.1f°)", targetRoll);
        } else if (targetRoll > 0f) {
            centerLabel = String.format(Locale.getDefault(), "Trái %.1f°", targetRoll);
        } else {
            centerLabel = String.format(Locale.getDefault(), "Phải %.1f°", Math.abs(targetRoll));
        }
        canvas.drawText(centerLabel, centerX, labelY, textPaint);

        if (!smoother.isSettled() && isShown() && getWindowVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        } else {
            lastFrameNanos = 0L;
        }
    }
}
