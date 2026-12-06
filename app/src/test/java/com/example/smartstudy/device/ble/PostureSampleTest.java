package com.example.smartstudy.device.ble;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class PostureSampleTest {
    private static final String SAMPLE = "Lung tren:  2.3° | Lung duoi:  1.1° | [AI:ngoi_thang,97%] | "
            + "[CSV:2.3,1.1,0.5,-0.2,0.010,0.020,0.999,-0.010,0.015,0.998,0.025]";

    @Test public void readsFirmwareCsvInDocumentedOrder() {
        PostureSample sample = PostureSample.parse(SAMPLE);
        assertNotNull(sample);
        assertEquals(2.3f, sample.upperPitch, 0.001f);
        assertEquals(1.1f, sample.lowerPitch, 0.001f);
        assertEquals(0.5f, sample.upperRoll, 0.001f);
        assertEquals(-0.2f, sample.lowerRoll, 0.001f);
        assertEquals(97f, sample.confidence, 0.001f);
        assertTrue(sample.upright());
        assertFalse(sample.moving);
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

    @Test public void preservesMotionPauseAndCalibrationMarker() {
        PostureSample sample = PostureSample.parse(SAMPLE + " [NHAN CALIB] [CHUYEN DONG: TAM DUNG]");
        assertNotNull(sample);
        assertTrue(sample.moving);
    }

    @Test public void supportsAllDocumentedAiLabels() {
        for (String label : new String[]{"ngoi_thang", "gu_nhe", "gu_nang", "nghieng_trai", "nghieng_phai"}) {
            PostureSample sample = PostureSample.parse(SAMPLE.replace("ngoi_thang", label));
            assertNotNull(sample);
            assertEquals(label, sample.label);
            assertTrue(sample.knownLabel());
            assertEquals(label.equals("ngoi_thang"), sample.upright());
        }
    }

    @Test public void unknownAiLabelIsNotTreatedAsUpright() {
        PostureSample sample = PostureSample.parse(SAMPLE.replace("ngoi_thang", "sensor_error"));
        assertNotNull(sample);
        assertFalse(sample.knownLabel());
        assertFalse(sample.upright());
    }

    @Test public void rejectsMissingOrNonFiniteSensorFields() {
        assertNull(PostureSample.parse(SAMPLE.replace(",0.025]", "]")));
        assertNull(PostureSample.parse(SAMPLE.replace("CSV:2.3", "CSV:NaN")));
        assertNull(PostureSample.parse(SAMPLE.replace("CSV:2.3", "CSV:Infinity")));
        assertNull(PostureSample.parse(SAMPLE.replace("CSV:2.3", "CSV:181")));
        assertNull(PostureSample.parse(SAMPLE.replace("0.999", "NaN")));
        assertNull(PostureSample.parse(SAMPLE.replace("97%", "101%")));
        assertNull(PostureSample.parse("[NHAN CALIB]"));
        assertNull(PostureSample.parse("Loi cam bien"));
    }

    @Test public void usesCsvAnglesWithoutScrapingOtherNumbersFromText() {
        PostureSample sample = PostureSample.parse(SAMPLE.replace("Lung tren:  2.3°", "Lung tren:  99°")
                .replace("CSV:2.3,1.1", "CSV:-12.5,6.8"));
        assertNotNull(sample);
        assertEquals(-12.5f, sample.upperPitch, 0.001f);
        assertEquals(6.8f, sample.lowerPitch, 0.001f);
    }
}
