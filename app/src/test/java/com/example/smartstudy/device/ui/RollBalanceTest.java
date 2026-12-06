package com.example.smartstudy.device.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class RollBalanceTest {
    @Test public void mapsPositiveRollLeftAndNegativeRollRightWithClamping() {
        assertEquals(0f, RollBalanceView.computeNormalizedPosition(0f), 0.001f);
        // Positive roll1 = nghiêng Trái -> moves left (negative X)
        assertEquals(-0.4f, RollBalanceView.computeNormalizedPosition(10f), 0.001f);
        assertEquals(-1f, RollBalanceView.computeNormalizedPosition(40f), 0.001f);
        // Negative roll1 = nghiêng Phải -> moves right (positive X)
        assertEquals(0.4f, RollBalanceView.computeNormalizedPosition(-10f), 0.001f);
        assertEquals(1f, RollBalanceView.computeNormalizedPosition(-35f), 0.001f);
    }
}
