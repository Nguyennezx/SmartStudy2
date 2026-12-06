package com.example.smartstudy.device.ble;

import org.junit.Test;

import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SmartStudyBleFilterTest {
    @Test public void acceptsExactSmartStudyNameOrServiceUuidOnly() {
        assertTrue(SmartStudyBleClient.matchesSmartStudyDevice("SmartStudy-BLE", null));
        assertTrue(SmartStudyBleClient.matchesSmartStudyDevice("  smartstudy-ble ", Collections.emptyList()));
        assertTrue(SmartStudyBleClient.matchesSmartStudyDevice(
                null, Collections.singletonList(SmartStudyBleClient.SERVICE)));
        assertTrue(SmartStudyBleClient.matchesSmartStudyDevice(
                "ESP32", Collections.singletonList(SmartStudyBleClient.SERVICE)));

        assertFalse(SmartStudyBleClient.matchesSmartStudyDevice("Mi Band 8", null));
        assertFalse(SmartStudyBleClient.matchesSmartStudyDevice("SmartStudy-Other", null));
        assertFalse(SmartStudyBleClient.matchesSmartStudyDevice(null, Collections.emptyList()));
        assertFalse(SmartStudyBleClient.matchesSmartStudyDevice(
                "Other BLE", Collections.singletonList(UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb"))));
    }
}
