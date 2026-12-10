package com.example.smartstudy.study.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Vòng tròn tiến độ Pomodoro có viền sáng nhẹ, không cấp phát bộ nhớ trong onDraw. */
public final class PomodoroRingView extends View {
    private static final int DEFAULT_ACCENT = Color.parseColor("#6C7EE1");
    private static final int TRACK_COLOR = Color.parseColor("#EBEDF5");

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private float progress = 1f;
    private float glowStrokePx;
    private int accentColor = DEFAULT_ACCENT;

    public PomodoroRingView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public PomodoroRingView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public PomodoroRingView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        float mainStrokePx = 7f * density;
        glowStrokePx = 14f * density;

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(mainStrokePx);
        trackPaint.setColor(TRACK_COLOR);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(glowStrokePx);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(mainStrokePx);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);

        applyAccentColor();
    }

    public void setProgress(float fraction) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        if (Math.abs(progress - clamped) < 0.0005f) {
            return;
        }
        progress = clamped;
        invalidate();
    }

    public void setAccentColor(int color) {
        if (accentColor == color) {
            return;
        }
        accentColor = color;
        applyAccentColor();
        invalidate();
    }

    private void applyAccentColor() {
        progressPaint.setColor(accentColor);
        int glowColor = Color.argb(
                45,
                Color.red(accentColor),
                Color.green(accentColor),
                Color.blue(accentColor));
        glowPaint.setColor(glowColor);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float inset = glowStrokePx / 2f + 2f;
        float left = getPaddingLeft() + inset;
        float top = getPaddingTop() + inset;
        float right = w - getPaddingRight() - inset;
        float bottom = h - getPaddingBottom() - inset;
        float size = Math.max(0f, Math.min(right - left, bottom - top));
        float cx = (left + right) / 2f;
        float cy = (top + bottom) / 2f;
        arcBounds.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (arcBounds.width() <= 0f || arcBounds.height() <= 0f) {
            return;
        }
        canvas.drawOval(arcBounds, trackPaint);
        if (progress > 0f) {
            float sweep = 360f * progress;
            canvas.drawArc(arcBounds, -90f, sweep, false, glowPaint);
            canvas.drawArc(arcBounds, -90f, sweep, false, progressPaint);
        }
    }
}
