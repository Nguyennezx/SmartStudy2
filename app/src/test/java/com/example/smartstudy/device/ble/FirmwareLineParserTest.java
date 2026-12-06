package com.example.smartstudy.device.ble;

import org.junit.Test;

import static org.junit.Assert.*;

public class FirmwareLineParserTest {
    @Test public void parsesBleOkWithHealthySensors() {
        FirmwareLineParser parsed = FirmwareLineParser.parse("[BLE OK] MPU1=OK | MPU2=OK");
        assertTrue(parsed.bleOk);
        assertTrue(parsed.hasMpuStatus());
        assertEquals("OK", parsed.mpu1Status);
        assertEquals("OK", parsed.mpu2Status);
        assertEquals("MPU1=OK | MPU2=OK", parsed.formatMpuSummary());
        assertFalse(parsed.sensorError);
        assertTrue(parsed.recognized());
    }

    @Test public void detectsSensorErrorFromNonOkMpuStatusOrTag() {
        FirmwareLineParser mpuFail = FirmwareLineParser.parse("[BLE OK] MPU1=OK | MPU2=ERR");
        assertTrue(mpuFail.bleOk);
        assertTrue(mpuFail.sensorError);
        assertNull(mpuFail.sample);

        FirmwareLineParser sensorTag = FirmwareLineParser.parse(
                "[LOI CAM BIEN] | [AI:ngoi_thang,95%] | [CSV:2.0,1.0,0,0,0,0,1,0,0,1,0]");
        assertTrue(sensorTag.sensorError);
        assertNull(sensorTag.sample);
    }

    @Test public void distinguishesAllCalibrationLifecycleEvents() {
        FirmwareLineParser needs = FirmwareLineParser.parse("[NHAN CALIB]");
        assertTrue(needs.needsCalib);
        assertFalse(needs.calibSuccess);
        assertFalse(needs.calibrating);
        assertFalse(needs.calibError);

        FirmwareLineParser calibrating = FirmwareLineParser.parse("[CALIB] Dang lay moc 0 do...");
        assertTrue(calibrating.calibrating);
        assertFalse(calibrating.calibSuccess);

        FirmwareLineParser success = FirmwareLineParser.parse("[AUTO-CALIB SUCCESS] Base1=1.2 Base2=0.5");
        assertTrue(success.calibSuccess);
        assertFalse(success.needsCalib);

        FirmwareLineParser error = FirmwareLineParser.parse("[CALIB ERROR] Kiem tra day cam bien");
        assertTrue(error.calibError);
    }

    @Test public void recognizesReminderMotionPauseAndDebugAccelLines() {
        FirmwareLineParser reminder = FirmwareLineParser.parse("[REMINDER] Da ngoi 45 phut");
        assertTrue(reminder.reminder);
        assertTrue(reminder.recognized());

        FirmwareLineParser motion = FirmwareLineParser.parse("[CHUYEN DONG: TAM DUNG]");
        assertTrue(motion.motionPaused);
        assertTrue(motion.recognized());

        FirmwareLineParser debug = FirmwareLineParser.parse("[XYZ g] S1: 0.01,0.02,0.99 | S2: -0.01,0.01,1.00");
        assertTrue(debug.debugAccel);
        assertTrue(debug.recognized());
        assertNull(debug.sample);
    }
}
