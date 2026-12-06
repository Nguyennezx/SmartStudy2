package com.example.smartstudy.device.ble;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class BleLineDecoderTest {
    @Test public void handlesEveryUtf8PacketBoundary() {
        String line = "Lung tren:  2.3° | Lung duoi:  1.1° | [AI:ngoi_thang,97%]";
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        for (int split = 0; split <= bytes.length; split++) {
            BleLineDecoder decoder = new BleLineDecoder();
            List<String> actual = new ArrayList<>();
            actual.addAll(decoder.append(Arrays.copyOfRange(bytes, 0, split)));
            actual.addAll(decoder.append(Arrays.copyOfRange(bytes, split, bytes.length)));
            assertEquals("split=" + split, Collections.singletonList(line), actual);
        }
    }

    @Test public void retainsPartialLinesAndSeparatesMultipleFrames() {
        BleLineDecoder decoder = new BleLineDecoder();
        assertEquals(Arrays.asList("one", "two"), decoder.append("one\r\ntwo\npar".getBytes(StandardCharsets.UTF_8)));
        assertEquals(Collections.singletonList("partial"), decoder.append("tial\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void escapedBackslashNIsNotALineBreak() {
        BleLineDecoder decoder = new BleLineDecoder();
        assertTrue(decoder.append("data\\n".getBytes(StandardCharsets.UTF_8)).isEmpty());
        assertEquals(Collections.singletonList("data\\n"), decoder.append(new byte[]{10}));
    }

    @Test public void resettingConnectionCannotJoinTwoDevicesFrames() {
        BleLineDecoder decoder = new BleLineDecoder();
        decoder.append("old-part".getBytes(StandardCharsets.UTF_8));
        decoder.reset();
        assertEquals(Collections.singletonList("new-frame"), decoder.append("new-frame\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void dropsOversizedFrameAndRecoversAtNextNewline() {
        BleLineDecoder decoder = new BleLineDecoder();
        byte[] huge = new byte[9000];
        Arrays.fill(huge, (byte) 'x');
        assertTrue(decoder.append(huge).isEmpty());
        assertEquals(Collections.singletonList("valid"), decoder.append("tail\nvalid\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void rejectsDamagedUtf8InsteadOfReplacingItInsideSample() {
        BleLineDecoder decoder = new BleLineDecoder();
        assertTrue(decoder.append(new byte[]{(byte) 0xC3, (byte) 0x28, 10}).isEmpty());
        assertEquals(Collections.singletonList("ok"), decoder.append("ok\n".getBytes(StandardCharsets.UTF_8)));
    }
}
