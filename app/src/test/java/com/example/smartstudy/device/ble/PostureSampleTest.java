package com.example.smartstudy.device.ble;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class PostureSampleTest {
    private static final String SAMPLE = "Lung tren: 14.5° | Lung duoi:  5.2° | [AI:cui_truoc,98%] | "
            + "[CSV:14.5,5.2,1.2,0.4,0.231,0.012,-0.045,0.088,0.005,-0.010,0.004]";

    @Test public void readsFirmwareCsvInDocumentedOrderAndComputesSpineBend() {
        PostureSample sample = PostureSample.parse(SAMPLE);
        assertNotNull(sample);
        assertEquals(14.5f, sample.upperPitch, 0.001f);
        assertEquals(5.2f, sample.lowerPitch, 0.001f);
        assertEquals(9.3f, sample.spineBend(), 0.001f);
        assertEquals(1.2f, sample.upperRoll, 0.001f);
        assertEquals(0.4f, sample.lowerRoll, 0.001f);
        assertEquals(0.231f, sample.dx1, 0.001f);
        assertEquals(0.012f, sample.dy1, 0.001f);
        assertEquals(-0.045f, sample.dz1, 0.001f);
        assertEquals(0.088f, sample.dx2, 0.001f);
        assertEquals(0.005f, sample.dy2, 0.001f);
        assertEquals(-0.010f, sample.dz2, 0.001f);
        assertEquals(0.004f, sample.motion, 0.001f);
        assertEquals(98f, sample.confidence, 0.001f);
        assertEquals(PostureSample.LABEL_FORWARD, sample.label);
        assertFalse(sample.upright());
        assertTrue(sample.isBadAiLabel());
        assertFalse(sample.moving);
        assertFalse(sample.needsCalibration);
    }

    @Test public void parsesNotifyPacketsOfDefaultBlePayloadSize() {
        byte[] bytes = (SAMPLE + "\n").getBytes(StandardCharsets.UTF_8);
        BleLineDecoder decoder = new BleLineDecoder();
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < bytes.length; i += 20) {
            lines.addAll(decoder.append(Arrays.copyOfRange(bytes, i, Math.min(bytes.length, i + 20))));
        }
        assertEquals(1, lines.size());
        assertNotNull(PostureSample.parse(lines.get(0)));
    }

    @Test public void preservesMotionPauseAndNeedsCalibrationMarker() {
        PostureSample sample = PostureSample.parse(SAMPLE + " [NHAN CALIB] [CHUYEN DONG: TAM DUNG]");
        assertNotNull(sample);
        assertTrue(sample.moving);
        assertTrue(sample.needsCalibration);
    }

    @Test public void supportsAllFiveFirmwareAiLabels() {
        String[] labels = new String[]{
                PostureSample.LABEL_UPRIGHT,
                PostureSample.LABEL_FORWARD,
                PostureSample.LABEL_LEFT,
                PostureSample.LABEL_RIGHT,
                PostureSample.LABEL_RECLINE
        };
        for (String label : labels) {
            PostureSample sample = PostureSample.parse(SAMPLE.replace("cui_truoc", label));
            assertNotNull(sample);
            assertEquals(label, sample.label);
            assertTrue(sample.knownLabel());
            assertEquals(PostureSample.LABEL_UPRIGHT.equals(label), sample.upright());
            boolean expectedBad = PostureSample.LABEL_FORWARD.equals(label)
                    || PostureSample.LABEL_LEFT.equals(label)
                    || PostureSample.LABEL_RIGHT.equals(label);
            assertEquals(expectedBad, sample.isBadAiLabel());
        }
    }

    @Test public void unknownAiLabelIsNotTreatedAsUpright() {
        PostureSample sample = PostureSample.parse(SAMPLE.replace("cui_truoc", "gu_nhe"));
        assertNotNull(sample);
        assertFalse(sample.knownLabel());
        assertFalse(sample.upright());
        assertFalse(sample.isBadAiLabel());
    }

    @Test public void rejectsMissingOrNonFiniteSensorFields() {
        assertNull(PostureSample.parse(SAMPLE.replace(",0.004]", "]")));
        assertNull(PostureSample.parse(SAMPLE.replace("CSV:14.5", "CSV:NaN")));
        assertNull(PostureSample.parse(SAMPLE.replace("CSV:14.5", "CSV:Infinity")));
        assertNull(PostureSample.parse(SAMPLE.replace("CSV:14.5", "CSV:181")));
        assertNull(PostureSample.parse(SAMPLE.replace("-0.045", "NaN")));
        assertNull(PostureSample.parse(SAMPLE.replace("98%", "101%")));
        assertNull(PostureSample.parse("[NHAN CALIB]"));
        assertNull(PostureSample.parse("[LOI CAM BIEN] MPU1=ERR | MPU2=OK"));
    }

    @Test public void usesCsvAnglesWithoutScrapingOtherNumbersFromText() {
        PostureSample sample = PostureSample.parse(SAMPLE.replace("Lung tren: 14.5°", "Lung tren:  99°")
                .replace("CSV:14.5,5.2", "CSV:-12.5,6.8"));
        assertNotNull(sample);
        assertEquals(-12.5f, sample.upperPitch, 0.001f);
        assertEquals(6.8f, sample.lowerPitch, 0.001f);
    }
}
