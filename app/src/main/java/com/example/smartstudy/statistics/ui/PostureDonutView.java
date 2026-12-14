package com.example.smartstudy.statistics.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.example.smartstudy.R;

/**
 * Donut ring chart matching the SmartStudy Posture Statistics mockup:
 * bold center percentage + two-line caption inside a thick rounded progress ring.
 */
public class PostureDonutView extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private int percent = -1; // -1 = no data yet
    private final String captionLine1;
    private final String captionLine2;

    public PostureDonutView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(22f * density);
        trackPaint.setColor(0xFFECEAE6);

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(22f * density);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setColor(0xFF5E6FF3);

        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTextSize(34f * sp);
        valuePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        valuePaint.setColor(0xFF1A1F3C);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(12.5f * sp);
        labelPaint.setColor(0xFF5D6682);

        captionLine1 = context.getString(R.string.stats_donut_line1);
        captionLine2 = context.getString(R.string.stats_donut_line2);
    }

    // Cập nhật phần trăm hiển thị (0..100 hoặc -1 khi chưa có dữ liệu) và yêu cầu Canvas vẽ lại vòng tròn.
    public void setPercent(int nextPercent) {
        int clamped = nextPercent < 0 ? -1 : Math.max(0, Math.min(100, nextPercent));
        if (this.percent == clamped) return;
        this.percent = clamped;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int desired = Math.round(204f * density);
        int width = resolveSize(desired, widthMeasureSpec);
        int height = resolveSize(desired, heightMeasureSpec);
        int size = Math.min(width, height);
        setMeasuredDimension(size, size);
    }

    // Vẽ vòng nền, cung tròn tiến độ từ đỉnh 12 giờ và chữ phần trăm ở chính giữa bằng Canvas.
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0f) return;

        float stroke = trackPaint.getStrokeWidth();
        float pad = stroke / 2f + 4f;
        float left = (getWidth() - size) / 2f + pad;
        float top = (getHeight() - size) / 2f + pad;
        arcBounds.set(left, top, left + size - 2f * pad, top + size - 2f * pad);

        // Full background track ring
        canvas.drawArc(arcBounds, 0f, 360f, false, trackPaint);

        if (percent >= 0) {
            progressPaint.setColor(ringColor(percent));
            float sweep = Math.max(0f, Math.min(360f, 360f * percent / 100f));
            if (sweep > 0f) {
                canvas.drawArc(arcBounds, -90f, sweep, false, progressPaint);
            }
        }

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        String valueText = percent < 0 ? "—%" : (percent + "%");
        valuePaint.setColor(percent < 0 ? 0xFF7B85A1 : 0xFF1A1F3C);
        canvas.drawText(valueText, cx, cy - 2f, valuePaint);

        float lineGap = labelPaint.getFontSpacing();
        canvas.drawText(captionLine1, cx, cy + lineGap * 1.05f, labelPaint);
        canvas.drawText(captionLine2, cx, cy + lineGap * 2.0f, labelPaint);
    }

    private static int ringColor(int pct) {
        if (pct >= 75) return 0xFF5E6FF3; // Brand indigo matching mockup
        if (pct >= 50) return 0xFFE08A3C; // Warm amber
        return 0xFFD64545; // Alert red
    }
}
