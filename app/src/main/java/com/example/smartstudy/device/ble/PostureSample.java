package com.example.smartstudy.device.ble;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Firmware CSV protocol:
 * pitch1, pitch2, roll1, roll2, dx1, dy1, dz1, dx2, dy2, dz2, motion.
 */
public final class PostureSample {
    private static final Pattern CSV = Pattern.compile("\\[CSV:([^\\]]+)\\]");
    private static final Pattern AI = Pattern.compile("\\[AI:([a-zA-Z_]+),\\s*(\\d+(?:\\.\\d+)?)%\\]");

    public static final String LABEL_UPRIGHT = "ngoi_thang";
    public static final String LABEL_FORWARD = "cui_truoc";
    public static final String LABEL_LEFT = "nghieng_trai";
    public static final String LABEL_RIGHT = "nghieng_phai";
    public static final String LABEL_RECLINE = "nga_sau";

    public final float upperPitch;
    public final float lowerPitch;
    public final float upperRoll;
    public final float lowerRoll;
    public final float dx1, dy1, dz1;
    public final float dx2, dy2, dz2;
    public final float motion;
    public final float confidence;
    public final String label;
    public final boolean moving;
    public final boolean needsCalibration;

    private PostureSample(float[] values, String label, float confidence,
                          boolean moving, boolean needsCalibration) {
        this.upperPitch = values[0];
        this.lowerPitch = values[1];
        this.upperRoll = values[2];
        this.lowerRoll = values[3];
        this.dx1 = values[4];
        this.dy1 = values[5];
        this.dz1 = values[6];
        this.dx2 = values[7];
        this.dy2 = values[8];
        this.dz2 = values[9];
        this.motion = values[10];
        this.label = label;
        this.confidence = confidence;
        this.moving = moving;
        this.needsCalibration = needsCalibration;
    }

    // Tách 11 chỉ số trong thẻ [CSV:...] và nhãn + độ tự tin trong thẻ [AI:...] thành đối tượng PostureSample.
    public static PostureSample parse(String line) {
        if (line == null) return null;
        Matcher csv = CSV.matcher(line);
        Matcher ai = AI.matcher(line);
        if (!csv.find() || !ai.find()) return null;
        String[] fields = csv.group(1).split(",", -1);
        if (fields.length != 11) return null;
        float[] values = new float[11];
        try {
            for (int i = 0; i < fields.length; i++) {
                values[i] = Float.parseFloat(fields[i].trim());
                if (!Float.isFinite(values[i])) return null;
            }
            // Reject corrupt orientation data; accelerometer offsets and motion stay firmware-owned.
            for (int i = 0; i < 4; i++) {
                if (Math.abs(values[i]) > 180f) return null;
            }
            float confidence = Float.parseFloat(ai.group(2));
            if (!Float.isFinite(confidence) || confidence < 0f || confidence > 100f) return null;
            return new PostureSample(
                    values,
                    ai.group(1).toLowerCase(Locale.ROOT),
                    confidence,
                    line.contains("[CHUYEN DONG: TAM DUNG]"),
                    line.contains("[NHAN CALIB]"));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    // Tính độ cong cột sống ngay trên app theo công thức: góc lưng trên - góc lưng dưới.
    public float spineBend() {
        return upperPitch - lowerPitch;
    }

    // Kiểm tra nhãn AI nhận được có thuộc 1 trong 5 nhãn chuẩn hay không.
    public boolean knownLabel() {
        return LABEL_UPRIGHT.equals(label)
                || LABEL_FORWARD.equals(label)
                || LABEL_LEFT.equals(label)
                || LABEL_RIGHT.equals(label)
                || LABEL_RECLINE.equals(label);
    }

    // Trả về true nếu nhãn AI thuộc nhóm tư thế xấu (cúi trước, nghiêng trái hoặc nghiêng phải).
    public boolean isBadAiLabel() {
        return LABEL_FORWARD.equals(label)
                || LABEL_LEFT.equals(label)
                || LABEL_RIGHT.equals(label);
    }

    // Trả về true nếu nhãn AI là ngồi thẳng.
    public boolean upright() {
        return LABEL_UPRIGHT.equals(label);
    }
}
