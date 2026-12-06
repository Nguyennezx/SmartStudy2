package com.example.smartstudy.device.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class PoseSmootherTest {
    @Test public void firstSampleShowsItsActualPoseImmediately() {
        PoseSmoother motion = new PoseSmoother();
        motion.setTarget(23, true);
        assertEquals(23, motion.angle(), 0);
        assertTrue(motion.isSettled());
    }

    @Test public void sparseSamplesProduceIntermediateFramesWithoutOvershoot() {
        PoseSmoother motion = new PoseSmoother();
        motion.setTarget(0, true);
        motion.setTarget(45, true);
        assertEquals(0, motion.angle(), 0);
        for (int i = 0; i < 6; i++) {
            float previous = motion.angle();
            motion.advance(1.0 / 60);
            assertTrue(motion.angle() > previous);
            assertTrue(motion.angle() < 45);
        }
        assertTrue(motion.angle() > 35);
        motion.advance(1);
        assertEquals(45, motion.angle(), 0);
        assertTrue(motion.isSettled());
    }

    @Test public void newerSamplesRetargetInPlaceRatherThanQueueOrRestart() {
        PoseSmoother motion = new PoseSmoother();
        motion.setTarget(0, true);
        motion.setTarget(40, true);
        motion.advance(0.05);
        float inFlight = motion.angle();
        motion.setTarget(-20, true);
        assertEquals(inFlight, motion.angle(), 0);
        motion.advance(0.016);
        assertTrue(motion.angle() < inFlight);
        assertTrue(motion.angle() > -20);
        motion.advance(1);
        assertEquals(-20, motion.angle(), 0);
    }

    @Test public void movementDoesNotDependOnDisplayRefreshRate() {
        PoseSmoother slow = new PoseSmoother();
        PoseSmoother fast = new PoseSmoother();
        slow.setTarget(0, true);
        fast.setTarget(0, true);
        slow.setTarget(60, true);
        fast.setTarget(60, true);
        for (int i = 0; i < 3; i++) slow.advance(1.0 / 30);
        for (int i = 0; i < 12; i++) fast.advance(1.0 / 120);
        assertEquals(slow.angle(), fast.angle(), 0.001f);
    }

    @Test public void lostDataClearsOldPoseAndReconnectDoesNotReplayIt() {
        PoseSmoother motion = new PoseSmoother();
        motion.setTarget(25, true);
        motion.setTarget(50, true);
        motion.setTarget(50, false);
        motion.advance(1);
        assertEquals(0, motion.angle(), 0);
        assertTrue(motion.isSettled());
        motion.setTarget(-10, true);
        assertEquals(-10, motion.angle(), 0);
    }

    @Test public void invalidInputCannotPoisonFollowingFrames() {
        PoseSmoother motion = new PoseSmoother();
        motion.setTarget(Float.NaN, true);
        motion.advance(0.016);
        assertEquals(0, motion.angle(), 0);
        motion.setTarget(15, true);
        motion.advance(Double.NaN);
        motion.advance(-1);
        assertEquals(15, motion.angle(), 0);
    }
}
