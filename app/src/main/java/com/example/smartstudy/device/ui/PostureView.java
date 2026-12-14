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
    public enum Tone { NEUTRAL, GOOD, RECLINE, WARNING, DANGER }

    static final float HIP_X = 132f;
    static final float HIP_Y = 174f;
    static final float SHOULDER_LOCAL_X = 6f;
    static final float SHOULDER_LOCAL_Y = -60f;
    static final float UPPER_ARM_LENGTH = 38f;
    static final float FOREARM_LENGTH = 38f;
    private static final float MAX_ARM_REACH = 73f;
    private static final float MIN_ARM_REACH = 18f;

    /** Constant-length 2-segment arm pose so the arm never stretches at any torso tilt. */
    public static final class ArmPose {
        public final float shoulderX, shoulderY;
        public final float elbowX, elbowY;
        public final float handX, handY;

        ArmPose(float shoulderX, float shoulderY, float elbowX, float elbowY,
                float handX, float handY) {
            this.shoulderX = shoulderX;
            this.shoulderY = shoulderY;
            this.elbowX = elbowX;
            this.elbowY = elbowY;
            this.handX = handX;
            this.handY = handY;
        }
    }

    // Tính tọa độ vai, khuỷu tay và bàn tay bằng định lý cosin 2 đoạn xương cố định để cánh tay không bị kéo giãn.
    public static ArmPose computeArmPose(float displayedAngleDegrees) {
        double radians = Math.toRadians(displayedAngleDegrees);
        float cos = (float) Math.cos(radians);
        float sin = (float) Math.sin(radians);
        float shoulderX = HIP_X + SHOULDER_LOCAL_X * cos - SHOULDER_LOCAL_Y * sin;
        float shoulderY = HIP_Y + SHOULDER_LOCAL_X * sin + SHOULDER_LOCAL_Y * cos;

        // Keyboard sits ergonomically in front of the person; hand slides gently as torso leans.
        float targetX = Math.min(218f, 194f + Math.max(0f, displayedAngleDegrees) * 0.45f);
        float targetY = 150f;
        float dx = targetX - shoulderX;
        float dy = targetY - shoulderY;
        float dist = (float) Math.hypot(dx, dy);

        float handX = targetX;
        float handY = targetY;
        if (dist < 1e-3f) {
            dx = 1f;
            dy = 0f;
            dist = MIN_ARM_REACH;
            handX = shoulderX + dist;
            handY = shoulderY;
        } else if (dist > MAX_ARM_REACH) {
            float scale = MAX_ARM_REACH / dist;
            handX = shoulderX + dx * scale;
            handY = shoulderY + dy * scale;
            dist = MAX_ARM_REACH;
        } else if (dist < MIN_ARM_REACH) {
            float scale = MIN_ARM_REACH / dist;
            handX = shoulderX + dx * scale;
            handY = shoulderY + dy * scale;
            dist = MIN_ARM_REACH;
        }

        // Exact 2-bone law of cosines: upper arm and forearm keep constant lengths.
        float l1 = UPPER_ARM_LENGTH;
        float l2 = FOREARM_LENGTH;
        float cosA = (l1 * l1 + dist * dist - l2 * l2) / (2f * l1 * dist);
        cosA = Math.max(-1f, Math.min(1f, cosA));
        float baseAngle = (float) Math.atan2(handY - shoulderY, handX - shoulderX);
        float elbowAngle = baseAngle + (float) Math.acos(cosA);
        float elbowX = shoulderX + l1 * (float) Math.cos(elbowAngle);
        float elbowY = shoulderY + l1 * (float) Math.sin(elbowAngle);
        return new ArmPose(shoulderX, shoulderY, elbowX, elbowY, handX, handY);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final DashPathEffect dashed = new DashPathEffect(new float[]{5, 6}, 0);
    private final PoseSmoother motion = new PoseSmoother();
    private float angle, baseline;
    private boolean enabled;
    private Tone tone = Tone.NEUTRAL;
    private long lastFrameNanos;

    public PostureView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        int width = resolveSize(Math.round(360f * density), widthMeasureSpec);
        // Preserve the drawing's aspect ratio in both narrow tablet columns and phone cards.
        int height = Math.round(Math.min(width * 244f / 360f, 320f * density));
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    /** Angles are signed: positive leans forward, negative leans backward. */
    public void setPose(float angle, float baseline, boolean outside, boolean enabled) {
        setPose(angle, baseline, outside, enabled, enabled);
    }

    /** Orientation stays live while the firmware temporarily pauses posture assessment. */
    public void setPose(float angle, float baseline, boolean outside, boolean hasData, boolean assessing) {
        Tone mapped = (!hasData || !assessing) ? Tone.NEUTRAL : outside ? Tone.WARNING : Tone.GOOD;
        setPose(angle, baseline, mapped, hasData);
    }

    // Cập nhật góc nghiêng thân trên và màu trạng thái (tốt/cảnh báo/nguy hiểm/ngả sau) rồi kích hoạt vẽ mượt.
    public void setPose(float angle, float baseline, Tone nextTone, boolean hasData) {
        Tone resolvedTone = hasData && nextTone != null ? nextTone : Tone.NEUTRAL;
        if (this.angle == angle && this.baseline == baseline
                && this.enabled == hasData && this.tone == resolvedTone) return;
        boolean wasSettled = motion.isSettled();
        this.angle = angle;
        this.baseline = baseline;
        this.enabled = hasData;
        this.tone = resolvedTone;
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

    // Vẽ khung cảnh bàn ghế cố định, thân người xoay quanh khớp hông, cánh tay 2 khớp và dây đai lưng trên Canvas.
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

        // Floor, chair and ergonomically positioned desk establish the frame of reference.
        fill(0xFFE3ECFA);
        canvas.drawOval(46, 234, 318, 249, paint);
        line(canvas, 42, 239, 318, 239, 0xFFB8C7E0, 1.5f);

        // Chair
        line(canvas, 88, 122, 99, 190, 0xFF8A9BBB, 7);
        line(canvas, 99, 190, 174, 190, 0xFF8A9BBB, 8);
        line(canvas, 103, 195, 97, 237, 0xFF8A9BBB, 4);
        line(canvas, 166, 195, 173, 237, 0xFF8A9BBB, 4);

        // Desk placed at natural sitting distance; legs stay clear of the person's knees/feet.
        line(canvas, 178, 158, 306, 158, 0xFF7F94BA, 5);
        line(canvas, 216, 162, 216, 237, 0xFF9BAECC, 4);
        line(canvas, 294, 162, 294, 237, 0xFF9BAECC, 4);
        // Laptop base & angled screen
        line(canvas, 196, 152, 242, 152, 0xFF546785, 3);
        line(canvas, 242, 152, 255, 114, 0xFF546785, 3);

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
        int accent = accentColor(tone);
        int shirt = shirtColor(tone);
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

        // Constant-length 2-segment arm follows the shoulder smoothly without ever stretching.
        ArmPose arm = computeArmPose(displayedAngle);
        path.reset();
        path.moveTo(arm.shoulderX, arm.shoulderY);
        path.lineTo(arm.elbowX, arm.elbowY);
        path.lineTo(arm.handX, arm.handY);
        strokePath(canvas, 0xFF536789, 11);
        strokePath(canvas, 0xFFF8FAFF, 7);
        // Short shirt sleeve cap at the shoulder for a natural joint.
        float sleeveRatio = 0.34f;
        float sleeveX = arm.shoulderX + (arm.elbowX - arm.shoulderX) * sleeveRatio;
        float sleeveY = arm.shoulderY + (arm.elbowY - arm.shoulderY) * sleeveRatio;
        line(canvas, arm.shoulderX, arm.shoulderY, sleeveX, sleeveY, 0xFF536789, 12);
        line(canvas, arm.shoulderX, arm.shoulderY, sleeveX, sleeveY, shirt, 8);
        // Rounded hand resting near keyboard
        fill(0xFFF8FAFF);
        canvas.drawCircle(arm.handX, arm.handY, 4.2f, paint);
        stroke(0xFF536789, 1.8f);
        canvas.drawCircle(arm.handX, arm.handY, 4.2f, paint);

        fill(accent);
        canvas.drawCircle(HIP_X, HIP_Y, 5, paint);
        canvas.restore();
        if (!motion.isSettled() && isShown() && getWindowVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        } else {
            lastFrameNanos = 0;
        }
    }

    private static int accentColor(Tone tone) {
        switch (tone) {
            case GOOD: return 0xFF59B89F;
            case RECLINE: return 0xFF6C7AF0;
            case WARNING: return 0xFFE69360;
            case DANGER: return 0xFFE04F4F;
            default: return 0xFF9BA8BF;
        }
    }

    private static int shirtColor(Tone tone) {
        switch (tone) {
            case GOOD: return 0xFFC7E9E4;
            case RECLINE: return 0xFFDCE1FF;
            case WARNING: return 0xFFFFE0CA;
            case DANGER: return 0xFFFFD6D6;
            default: return 0xFFD4DCE9;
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
