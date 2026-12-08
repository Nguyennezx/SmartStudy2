package com.example.smartstudy.device.ble;

import org.junit.Test;

import static org.junit.Assert.*;

public class SessionTimeTrackerTest {
    @Test public void accumulatesGoodBadTimeAlertsAndPausesOnMotion() {
        SessionTimeTracker tracker = new SessionTimeTracker();
        PostureEvaluator.Result good = new PostureEvaluator.Result(
                PostureEvaluator.Category.UPRIGHT, false, false, 0L);
        PostureEvaluator.Result badBeforeAlert = new PostureEvaluator.Result(
                PostureEvaluator.Category.FORWARD_SLOUCH, true, false, 2_000L);
        PostureEvaluator.Result badAlert = new PostureEvaluator.Result(
                PostureEvaluator.Category.FORWARD_SLOUCH, true, true, 4_000L);
        PostureEvaluator.Result moving = new PostureEvaluator.Result(
                PostureEvaluator.Category.MOVING, false, false, 0L);

        // First sample establishes baseline timestamp (0 ms delta)
        SessionTimeTracker.Snapshot s0 = tracker.onSample(good, 1_000L);
        assertEquals(0L, s0.trackedMs);
        assertEquals(-1, s0.goodPercent());

        // +1500 ms upright
        SessionTimeTracker.Snapshot s1 = tracker.onSample(good, 2_500L);
        assertEquals(1_500L, s1.trackedMs);
        assertEquals(1_500L, s1.goodMs);
        assertEquals(0L, s1.badMs);
        assertEquals(100, s1.goodPercent());

        // +1000 ms bad before alert, then +500 ms bad with alert active
        tracker.onSample(badBeforeAlert, 3_500L);
        SessionTimeTracker.Snapshot s2 = tracker.onSample(badAlert, 4_000L);
        assertEquals(3_000L, s2.trackedMs);
        assertEquals(1_500L, s2.goodMs);
        assertEquals(1_500L, s2.badMs);
        assertEquals(1_500L, s2.forwardMs);
        assertEquals(0L, s2.leftMs);
        assertEquals(0L, s2.rightMs);
        assertEquals(50, s2.goodPercent());
        assertEquals(1, s2.alertCount);

        // Staying in same active alert does NOT double-count alertCount
        SessionTimeTracker.Snapshot s3 = tracker.onSample(badAlert, 4_500L);
        assertEquals(1, s3.alertCount);

        // Moving pauses tracking; gap after moving does not add phantom time
        SessionTimeTracker.Snapshot sMove = tracker.onSample(moving, 5_000L);
        assertTrue(sMove.pausedByMotion);
        assertEquals(3_500L, sMove.trackedMs);

        // Sustained moving >= 5s resets sedentary 45-min sitting counter
        SessionTimeTracker.Snapshot sMoveLong = tracker.onSample(moving, 10_200L);
        assertEquals(0L, sMoveLong.sedentaryMs);

        // Resuming upright restarts tick cleanly without counting the moving interval
        SessionTimeTracker.Snapshot sResume = tracker.onSample(good, 12_000L);
        assertFalse(sResume.pausedByMotion);
        assertEquals(3_500L, sResume.trackedMs);
    }

    @Test public void preservesCalibrationTimeAcrossSessionResetAndFormatsDurations() {
        SessionTimeTracker tracker = new SessionTimeTracker();
        tracker.onCalibrated(1_700_000_000_000L);
        tracker.onReminder(1_700_000_050_000L);
        SessionTimeTracker.Snapshot afterReset = tracker.resetSession();
        assertEquals(1_700_000_000_000L, afterReset.calibratedAtWallMs);
        assertEquals(0L, afterReset.lastReminderAtWallMs);
        assertEquals(0L, afterReset.trackedMs);
        assertEquals(0, afterReset.alertCount);

        assertEquals("00:00", SessionTimeTracker.Snapshot.formatDuration(0L));
        assertEquals("02:05", SessionTimeTracker.Snapshot.formatDuration(125_000L));
        assertEquals("1:05:09", SessionTimeTracker.Snapshot.formatDuration(3_909_000L));
    }
}
