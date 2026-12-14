package com.example.smartstudy.statistics.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.example.smartstudy.statistics.data.PostureStatsCalculator;

import java.util.Collections;
import java.util.List;

/**
 * Rounded column chart showing stable-posture % per day/period bucket (T2..CN, Sáng..Tối, Tuần 1..4).
 * Buckets with no tracked data render as muted empty tracks with "—" instead of misleading 0%.
 */
public class PostureBarChartView extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private List<PostureStatsCalculator.BarBucket> buckets = Collections.emptyList();

    public PostureBarChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float sp = getResources().getDisplayMetrics().scaledDensity;

        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(0xFFF0F4FC);

        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(0xFF88B6F6);

        percentPaint.setTextAlign(Paint.Align.CENTER);
        percentPaint.setTextSize(11f * sp);
        percentPaint.setColor(0xFF5A6582);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(12f * sp);
        labelPaint.setColor(0xFF5A6582);
    }

    // Truyền danh sách cột dữ liệu mới và yêu cầu Canvas vẽ lại biểu đồ cột.
    public void setBuckets(List<PostureStatsCalculator.BarBucket> nextBuckets) {
        this.buckets = nextBuckets == null ? Collections.emptyList() : nextBuckets;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int width = resolveSize(Math.round(320f * density), widthMeasureSpec);
        int height = resolveSize(Math.round(148f * density), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    // Vẽ khung cột nền, cột phần trăm bo tròn đổi màu theo mức ổn định và nhãn trục ngang trên Canvas.
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (buckets.isEmpty()) return;

        float density = getResources().getDisplayMetrics().density;
        float padH = 8f * density;
        float topArea = 24f * density;
        float bottomArea = 26f * density;
        float chartTop = topArea;
        float chartBottom = Math.max(chartTop + 24f * density, getHeight() - bottomArea);
        float maxBarHeight = chartBottom - chartTop;

        int count = buckets.size();
        float usableWidth = Math.max(1f, getWidth() - 2f * padH);
        float slotWidth = usableWidth / count;
        float barWidth = Math.min(28f * density, slotWidth * 0.54f);
        float cornerRadius = 7f * density;

        for (int i = 0; i < count; i++) {
            PostureStatsCalculator.BarBucket bucket = buckets.get(i);
            float cx = padH + slotWidth * (i + 0.5f);
            float left = cx - barWidth / 2f;
            float right = cx + barWidth / 2f;

            // Background slot track
            barRect.set(left, chartTop, right, chartBottom);
            canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, trackPaint);

            int pct = bucket.percent();
            if (pct >= 0) {
                float fillHeight = Math.max(8f * density, maxBarHeight * (pct / 100f));
                float fillTop = chartBottom - fillHeight;
                barPaint.setColor(barColor(pct, bucket.highlighted));
                barRect.set(left, fillTop, right, chartBottom);
                canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, barPaint);

                percentPaint.setColor(bucket.highlighted ? 0xFF3E4EB8 : 0xFF5A6582);
                percentPaint.setTypeface(bucket.highlighted
                        ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD) : Typeface.DEFAULT);
                canvas.drawText(pct + "%", cx, Math.max(14f * density, fillTop - 6f * density), percentPaint);
            } else {
                percentPaint.setColor(0xFFA0A9BF);
                percentPaint.setTypeface(Typeface.DEFAULT);
                canvas.drawText("—", cx, chartTop + maxBarHeight / 2f + 4f * density, percentPaint);
            }

            labelPaint.setColor(bucket.highlighted ? 0xFF1A1F3C : 0xFF5A6582);
            labelPaint.setTypeface(bucket.highlighted
                    ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD) : Typeface.DEFAULT);
            canvas.drawText(bucket.label, cx, getHeight() - 6f * density, labelPaint);
        }
    }

    private static int barColor(int pct, boolean highlighted) {
        if (pct < 50) return highlighted ? 0xFFD64545 : 0xFFE98A8A;
        if (pct < 75) return highlighted ? 0xFFE08A3C : 0xFFF2B679;
        return highlighted ? 0xFF5E6FF3 : 0xFF88B6F6;
    }
}
