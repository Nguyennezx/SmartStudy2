package com.example.smartstudy.device.ble;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Firmware protocol: pitch1,pitch2,roll1,roll2,accel1 xyz,accel2 xyz,motion. */
public final class PostureSample {
    private static final Pattern CSV = Pattern.compile("\\[CSV:([^\\]]+)\\]");
    private static final Pattern AI = Pattern.compile("\\[AI:([a-z_]+),\\s*(\\d+(?:\\.\\d+)?)%\\]");
    public final float upperPitch, lowerPitch, upperRoll, lowerRoll, confidence;
    public final String label;
    public final boolean moving;

    private PostureSample(float[] values, String label, float confidence, boolean moving) {
        upperPitch = values[0];
        lowerPitch = values[1];
        upperRoll = values[2];
        lowerRoll = values[3];
        this.label = label;
        this.confidence = confidence;
        this.moving = moving;
    }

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
            // Reject corrupt orientation data; accelerometer units stay firmware-owned.
            for (int i = 0; i < 4; i++) if (Math.abs(values[i]) > 180) return null;
            float confidence = Float.parseFloat(ai.group(2));
            if (!Float.isFinite(confidence) || confidence < 0 || confidence > 100) return null;
            return new PostureSample(values, ai.group(1).toLowerCase(Locale.ROOT), confidence,
                    line.contains("[CHUYEN DONG: TAM DUNG]"));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public boolean knownLabel() {
        return label.equals("ngoi_thang") || label.equals("gu_nhe") || label.equals("gu_nang")
                || label.equals("nghieng_trai") || label.equals("nghieng_phai");
    }

    public boolean upright() { return label.equals("ngoi_thang"); }
}
