package com.example.smartstudy.device.ble;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses ESP32 SmartStudy-BLE event/status/debug/data lines without relying on Android APIs.
 */
public final class FirmwareLineParser {
    private static final Pattern MPU_STATUS = Pattern.compile("MPU([12])\\s*=\\s*([^|\\s\\]]+)", Pattern.CASE_INSENSITIVE);

    public final String rawLine;
    public final boolean bleOk;
    public final String mpu1Status;
    public final String mpu2Status;
    public final boolean sensorError;
    public final boolean calibrating;
    public final boolean calibSuccess;
    public final boolean calibError;
    public final boolean needsCalib;
    public final boolean motionPaused;
    public final boolean reminder;
    public final boolean debugAccel;
    public final PostureSample sample;

    private FirmwareLineParser(
            String rawLine,
            boolean bleOk,
            String mpu1Status,
            String mpu2Status,
            boolean sensorError,
            boolean calibrating,
            boolean calibSuccess,
            boolean calibError,
            boolean needsCalib,
            boolean motionPaused,
            boolean reminder,
            boolean debugAccel,
            PostureSample sample) {
        this.rawLine = rawLine;
        this.bleOk = bleOk;
        this.mpu1Status = mpu1Status;
        this.mpu2Status = mpu2Status;
        this.sensorError = sensorError;
        this.calibrating = calibrating;
        this.calibSuccess = calibSuccess;
        this.calibError = calibError;
        this.needsCalib = needsCalib;
        this.motionPaused = motionPaused;
        this.reminder = reminder;
        this.debugAccel = debugAccel;
        this.sample = sample;
    }

    // Phân tích 1 dòng chữ nhận từ BLE để bắt các thẻ sự kiện/trạng thái ([BLE OK], [CALIB], [REMINDER], lỗi cảm biến...) và dữ liệu mẫu.
    public static FirmwareLineParser parse(String line) {
        String text = line == null ? "" : line;
        String upper = text.toUpperCase(Locale.ROOT);
        boolean bleOk = upper.contains("[BLE OK]");
        String mpu1 = null;
        String mpu2 = null;
        boolean mpuBad = false;
        Matcher matcher = MPU_STATUS.matcher(text);
        while (matcher.find()) {
            String index = matcher.group(1);
            String status = matcher.group(2) == null ? "" : matcher.group(2).trim();
            if ("1".equals(index)) mpu1 = status;
            else if ("2".equals(index)) mpu2 = status;
            if (!"OK".equalsIgnoreCase(status)) {
                mpuBad = true;
            }
        }
        boolean sensorError = upper.contains("[LOI CAM BIEN]") || mpuBad;
        boolean calibrating = upper.contains("[CALIB] DANG LAY MOC")
                || (upper.contains("[CALIB]") && upper.contains("LAY MOC"));
        boolean calibSuccess = upper.contains("[AUTO-CALIB SUCCESS]");
        boolean calibError = upper.contains("[CALIB ERROR]");
        boolean needsCalib = upper.contains("[NHAN CALIB]");
        boolean motionPaused = upper.contains("[CHUYEN DONG: TAM DUNG]");
        boolean reminder = upper.contains("[REMINDER]");
        boolean debugAccel = upper.contains("[XYZ G]");
        PostureSample sample = sensorError ? null : PostureSample.parse(text);
        return new FirmwareLineParser(
                text, bleOk, mpu1, mpu2, sensorError, calibrating, calibSuccess,
                calibError, needsCalib, motionPaused, reminder, debugAccel, sample);
    }

    // Kiểm tra dòng nhận được có chứa trạng thái MPU1 hoặc MPU2 hay không.
    public boolean hasMpuStatus() {
        return mpu1Status != null || mpu2Status != null;
    }

    // Định dạng gọn chuỗi trạng thái "MPU1=... | MPU2=..." để hiển thị lên giao diện.
    public String formatMpuSummary() {
        if (!hasMpuStatus()) return "";
        if (mpu1Status != null && mpu2Status != null) {
            return "MPU1=" + mpu1Status + " | MPU2=" + mpu2Status;
        }
        return mpu1Status != null ? "MPU1=" + mpu1Status : "MPU2=" + mpu2Status;
    }

    // Trả về true nếu dòng chữ khớp với bất kỳ thẻ sự kiện, trạng thái hay mẫu đo hợp lệ nào.
    public boolean recognized() {
        return sample != null || bleOk || hasMpuStatus() || sensorError
                || calibrating || calibSuccess || calibError || needsCalib
                || motionPaused || reminder || debugAccel;
    }
}
