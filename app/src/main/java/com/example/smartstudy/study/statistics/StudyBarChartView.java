package com.example.smartstudy.study.statistics;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

/**
 * Rounded vertical bar chart on Canvas for study time (7 days) and assignment status counts.
 * Empty bars render muted slot tracks with an optional marker instead of misleading spikes.
 */
public class StudyBarChartView extends View {
    public static final class BarEntry {
        public final String label;
        public final float value;
        public final String valueText;
        public final int barColor;
        public final boolean highlighted;

        public BarEntry(
                String label,
                float value,
                String valueText,
                int barColor,
                boolean highlighted) {
            this.label = label == null ? "" : label;
            this.value = Math.max(0f, value);
            this.valueText = valueText == null ? "" : valueText;
            this.barColor = barColor;
            this.highlighted = highlighted;
        }
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private List<BarEntry> entries = Collections.emptyList();
    private float maxScale = 0f;
    private float referenceValue = 0f;
    @Nullable
    private String referenceLabel;
    @Nullable
    private String emptyMarker;

    public StudyBarChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;

        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(0xFFF0F4FC);

        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(0xFF5E6FF3);

        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTextSize(11f * sp);
        valuePaint.setColor(0xFF4A5472);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(11.5f * sp);
        labelPaint.setColor(0xFF5A6582);

        refLinePaint.setStyle(Paint.Style.STROKE);
        refLinePaint.setStrokeWidth(Math.max(1f, 1.2f * density));
        refLinePaint.setColor(0xFFC4CEE8);
        refLinePaint.setPathEffect(new DashPathEffect(new float[]{5f * density, 4f * density}, 0f));

        refLabelPaint.setTextAlign(Paint.Align.RIGHT);
        refLabelPaint.setTextSize(10f * sp);
        refLabelPaint.setColor(0xFF68728F);
    }

    public void setData(List<BarEntry> entries) {
        setData(entries, 0f, 0f, null, null);
    }

    public void setData(
            List<BarEntry> entries,
            float maxScale,
            float referenceValue,
            @Nullable String referenceLabel,
            @Nullable String emptyMarker) {
        this.entries = entries == null ? Collections.emptyList() : entries;
        this.maxScale = Math.max(0f, maxScale);
        this.referenceValue = Math.max(0f, referenceValue);
        this.referenceLabel = referenceLabel;
        this.emptyMarker = emptyMarker;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int width = resolveSize(Math.round(320f * density), widthMeasureSpec);
        int height = resolveSize(Math.round(168f * density), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (entries.isEmpty()) {
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;
        float padH = 6f * density;
        float topArea = 26f * density;
        float bottomArea = 26f * density;
        float chartTop = topArea;
        float chartBottom = Math.max(chartTop + 24f * density, getHeight() - bottomArea);
        float maxBarHeight = chartBottom - chartTop;

        float dataMax = 0f;
        for (BarEntry entry : entries) {
            if (entry.value > dataMax) {
                dataMax = entry.value;
            }
        }
        float effectiveMax = Math.max(maxScale, dataMax);

        if (referenceValue > 0f && effectiveMax > 0f && referenceValue <= effectiveMax) {
            float refRatio = Math.min(1f, referenceValue / effectiveMax);
            float refY = chartBottom - (maxBarHeight * refRatio);
            canvas.drawLine(padH, refY, getWidth() - padH, refY, refLinePaint);
            if (referenceLabel != null && !referenceLabel.isEmpty()) {
                canvas.drawText(
                        referenceLabel,
                        getWidth() - padH,
                        Math.max(12f * density, refY - 4f * density),
                        refLabelPaint);
            }
        }

        int count = entries.size();
        float usableWidth = Math.max(1f, getWidth() - 2f * padH);
        float slotWidth = usableWidth / count;
        float barWidth = Math.min(34f * density, slotWidth * 0.56f);
        float cornerRadius = 7f * density;
        labelPaint.setTextSize((count <= 4 ? 11f : 11.5f) * sp);

        for (int i = 0; i < count; i++) {
            BarEntry entry = entries.get(i);
            float cx = padH + slotWidth * (i + 0.5f);
            float left = cx - barWidth / 2f;
            float right = cx + barWidth / 2f;

            barRect.set(left, chartTop, right, chartBottom);
            canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, trackPaint);

            if (entry.value > 0f && effectiveMax > 0f) {
                float ratio = Math.min(1f, entry.value / effectiveMax);
                float fillHeight = Math.max(8f * density, maxBarHeight * ratio);
                float fillTop = chartBottom - fillHeight;
                barPaint.setColor(entry.barColor);
                barRect.set(left, fillTop, right, chartBottom);
                canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, barPaint);

                if (!entry.valueText.isEmpty()) {
                    valuePaint.setColor(entry.highlighted ? entry.barColor : 0xFF4A5472);
                    valuePaint.setTypeface(entry.highlighted
                            ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                            : Typeface.DEFAULT);
                    canvas.drawText(
                            entry.valueText,
                            cx,
                            Math.max(14f * density, fillTop - 6f * density),
                            valuePaint);
                }
            } else if (emptyMarker != null && !emptyMarker.isEmpty()) {
                valuePaint.setColor(0xFFA0A9BF);
                valuePaint.setTypeface(Typeface.DEFAULT);
                canvas.drawText(
                        emptyMarker,
                        cx,
                        chartTop + maxBarHeight / 2f + 4f * density,
                        valuePaint);
            }

            labelPaint.setColor(entry.highlighted ? 0xFF1A1F3C : 0xFF5A6582);
            labelPaint.setTypeface(entry.highlighted
                    ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    : Typeface.DEFAULT);
            canvas.drawText(entry.label, cx, getHeight() - 6f * density, labelPaint);
        }
    }
}
