package com.example.smartstudy.device.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Side-view illustration: the upper body rotates at the hip, the room stays fixed. */
public class PostureView extends View {
    private static final float HIP_X = 132f;
    private static final float HIP_Y = 174f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final DashPathEffect dashed = new DashPathEffect(new float[]{5, 6}, 0);
    private final PoseSmoother motion = new PoseSmoother();
    private float angle, baseline;
    private boolean outside, enabled, assessing;
    private long lastFrameNanos;

    public PostureView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int width = resolveSize(Math.round(360f * density), widthMeasureSpec);
        // Preserve the drawing's aspect ratio in both narrow tablet columns and phone cards.
        int height = Math.round(Math.min(width * 260f / 360f, 360f * density));
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    /** Angles are signed: positive leans forward, negative leans backward. */
    public void setPose(float angle, float baseline, boolean outside, boolean enabled) {
        setPose(angle, baseline, outside, enabled, enabled);
    }

    /** Orientation stays live while the firmware temporarily pauses posture assessment. */
    public void setPose(float angle, float baseline, boolean outside, boolean hasData, boolean assessing) {
        if (this.angle == angle && this.baseline == baseline && this.outside == outside
                && this.enabled == hasData && this.assessing == assessing) return;
        boolean wasSettled = motion.isSettled();
        this.angle = angle;
        this.baseline = baseline;
        this.outside = outside;
        this.enabled = hasData;
        this.assessing = hasData && assessing;
        motion.setTarget(angle, hasData);
        if (wasSettled || !hasData) lastFrameNanos = 0;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        lastFrameNanos = 0;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        lastFrameNanos = 0;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.nanoTime();
        if (lastFrameNanos != 0) motion.advance((now - lastFrameNanos) / 1_000_000_000.0);
        lastFrameNanos = now;
        float scale = Math.min(getWidth() / 360f, getHeight() / 260f);
        canvas.save();
        canvas.translate((getWidth() - 360f * scale) / 2f,
                (getHeight() - 260f * scale) / 2f);
        canvas.scale(scale, scale);

        // A quiet floor, fixed chair and desk establish the frame of reference.
        fill(0xFFDCE7F8);
        canvas.drawOval(49, 234, 332, 249, paint);
        line(canvas, 42, 239, 333, 239, 0xFFADBDD8, 1.5f);
        line(canvas, 88, 122, 99, 190, 0xFF8A9BBB, 7);
        line(canvas, 99, 190, 174, 190, 0xFF8A9BBB, 8);
        line(canvas, 103, 195, 97, 237, 0xFF8A9BBB, 4);
        line(canvas, 166, 195, 173, 237, 0xFF8A9BBB, 4);
        line(canvas, 224, 163, 319, 163, 0xFF7F94BA, 5);
        line(canvas, 235, 167, 235, 237, 0xFF9BAECC, 4);
        line(canvas, 310, 167, 310, 237, 0xFF9BAECC, 4);
        line(canvas, 264, 155, 302, 155, 0xFF546785, 3);
        line(canvas, 302, 155, 313, 114, 0xFF546785, 3);

        // Legs are anchored to the seat and stay still when the upper body tilts.
        path.reset();
        path.moveTo(HIP_X, HIP_Y);
        path.lineTo(180, 181);
        path.quadTo(188, 181, 188, 191);
        path.lineTo(185, 226);
        strokePath(canvas, 0xFF536789, 18);
        strokePath(canvas, 0xFFA9BCDB, 14);
        line(canvas, 184, 231, 204, 233, 0xFF536789, 8);

        // Dashed baseline follows calibration; it never jumps the current body pose.
        canvas.save();
        canvas.rotate(enabled ? baseline : 0, HIP_X, HIP_Y);
        paint.setPathEffect(dashed);
        line(canvas, HIP_X, HIP_Y + 7, HIP_X, 43, 0xFF92A6C8, 2);
        paint.setPathEffect(null);
        canvas.restore();

        float displayedAngle = motion.angle();
        int accent = !assessing ? 0xFF9BA8BF : outside ? 0xFFE69360 : 0xFF59B89F;
        int shirt = !assessing ? 0xFFD4DCE9 : outside ? 0xFFFFE0CA : 0xFFC7E9E4;
        canvas.save();
        canvas.rotate(displayedAngle, HIP_X, HIP_Y);

        // Torso, neck and head rotate as one unit around the hip.
        path.reset();
        path.moveTo(119, 173);
        path.cubicTo(116, 148, 115, 119, 120, 103);
        path.quadTo(126, 91, 140, 98);
        path.cubicTo(152, 112, 146, 147, 146, 169);
        path.quadTo(134, 179, 119, 173);
        fill(shirt);
        canvas.drawPath(path, paint);
        strokePath(canvas, 0xFF536789, 2);
        line(canvas, 132, 96, 135, 82, 0xFF536789, 12);
        line(canvas, 132, 95, 135, 81, 0xFFF8FAFF, 9);

        fill(0xFFF8FAFF);
        canvas.drawOval(119, 49, 151, 86, paint);
        stroke(0xFF536789, 2);
        canvas.drawOval(119, 49, 151, 86, paint);
        fill(0xFFF8FAFF);
        path.reset();
        path.moveTo(149, 65);
        path.lineTo(156, 72);
        path.lineTo(149, 75);
        canvas.drawPath(path, paint);
        line(canvas, 150, 65, 156, 72, 0xFF536789, 1.5f);
        line(canvas, 156, 72, 150, 75, 0xFF536789, 1.5f);
        fill(0xFF7185AB);
        path.reset();
        path.moveTo(120, 73);
        path.cubicTo(108, 56, 121, 39, 137, 46);
        path.cubicTo(148, 40, 157, 49, 152, 57);
        path.quadTo(140, 66, 128, 58);
        path.lineTo(126, 73);
        path.close();
        canvas.drawPath(path, paint);
        strokePath(canvas, 0xFF536789, 1.5f);
        fill(0xFF536789);
        canvas.drawCircle(146, 65, 1.5f, paint);

        // Wearable and highlighted spine move with the torso.
        line(canvas, 122, 111, 125, 157, accent, 3);
        fill(0xFF3C4D68);
        canvas.drawRoundRect(114, 127, 124, 149, 4, 4, paint);
        line(canvas, 118, 133, 119, 142, 0xFFB8F2DF, 2);
        canvas.restore();

        // The shoulder follows the torso while the hand rests near the keyboard.
        double radians = Math.toRadians(displayedAngle);
        float shoulderX = HIP_X + (float) (7 * Math.cos(radians) + 65 * Math.sin(radians));
        float shoulderY = HIP_Y + (float) (7 * Math.sin(radians) - 65 * Math.cos(radians));
        path.reset();
        path.moveTo(shoulderX, shoulderY);
        path.lineTo((shoulderX + 257) / 2f, 151);
        path.lineTo(257, 155);
        strokePath(canvas, 0xFF536789, 11);
        strokePath(canvas, 0xFFF8FAFF, 7);
        fill(accent);
        canvas.drawCircle(HIP_X, HIP_Y, 5, paint);
        canvas.restore();
        if (!motion.isSettled() && isShown() && getWindowVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        } else {
            lastFrameNanos = 0;
        }
    }

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void line(Canvas canvas, float x1, float y1, float x2, float y2, int color, float width) {
        stroke(color, width);
        canvas.drawLine(x1, y1, x2, y2, paint);
    }

    private void strokePath(Canvas canvas, int color, float width) {
        stroke(color, width);
        canvas.drawPath(path, paint);
    }
}
