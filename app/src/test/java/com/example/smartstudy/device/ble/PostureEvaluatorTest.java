package com.example.smartstudy.device.ble;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.*;

public class PostureEvaluatorTest {
    private static PostureSample sample(float p1, float p2, float r1, float r2,
                                        String label, float conf, boolean moving) {
        String line = String.format(Locale.US,
                "Lung tren: %.1f° | Lung duoi: %.1f° | [AI:%s,%.1f%%] | "
                        + "[CSV:%.2f,%.2f,%.2f,%.2f,0,0,1,0,0,1,0.01]%s",
                p1, p2, label, conf, p1, p2, r1, r2,
                moving ? " [CHUYEN DONG: TAM DUNG]" : "");
        PostureSample parsed = PostureSample.parse(line);
        assertNotNull(parsed);
        return parsed;
    }

    @Test public void straightBackLeanExemptionMatchesExactFirmwareBoundaries() {
        // Inside exemption: 12 <= p1 <= 40, p2 >= 6, |p1 - p2| < 6, |r1| < 7.5
        PostureSample exempt = sample(20f, 16f, 7.4f, 0f, "cui_truoc", 98f, false);
        assertEquals(PostureEvaluator.Category.STRAIGHT_LEAN, PostureEvaluator.classify(exempt));

        // Breaks exemption: |p1 - p2| == 6
        PostureSample bent = sample(20f, 14f, 0f, 0f, "cui_truoc", 95f, false);
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH, PostureEvaluator.classify(bent));

        // Breaks exemption: |roll1| == 7.5 (not exempt, and pitch1 >= 12 -> bad)
        PostureSample rolled = sample(20f, 16f, 7.5f, 0f, "cui_truoc", 95f, false);
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH, PostureEvaluator.classify(rolled));

        // Breaks exemption: pitch2 < 6
        PostureSample lowPitch2 = sample(12f, 5.9f, 0f, 0f, "cui_truoc", 95f, false);
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH, PostureEvaluator.classify(lowPitch2));

        // Breaks exemption: pitch1 > 40
        PostureSample tooDeep = sample(40.1f, 38f, 0f, 0f, "cui_truoc", 95f, false);
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH, PostureEvaluator.classify(tooDeep));
    }

    @Test public void recliningExemptionMatchesFirmwareThreshold() {
        // pitch1 <= -6 and |roll1| < 10 -> neutral reclining, not bad even if AI is noisy
        PostureSample recline = sample(-6f, -3f, 9.9f, 0f, "nga_sau", 92f, false);
        assertEquals(PostureEvaluator.Category.RECLINING, PostureEvaluator.classify(recline));

        // |roll1| >= 10 while leaning back -> bad lateral lean
        PostureSample reclineRollLeft = sample(-8f, -3f, 10f, 0f, "nga_sau", 92f, false);
        assertEquals(PostureEvaluator.Category.LEAN_LEFT, PostureEvaluator.classify(reclineRollLeft));

        PostureSample reclineRollRight = sample(-8f, -3f, -10.5f, 0f, "nga_sau", 92f, false);
        assertEquals(PostureEvaluator.Category.LEAN_RIGHT, PostureEvaluator.classify(reclineRollRight));
    }

    @Test public void detectsAllBadPostureConditions() {
        // 1. pitch1 >= 12 (not exempt)
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH,
                PostureEvaluator.classify(sample(12f, 2f, 0f, 0f, "ngoi_thang", 90f, false)));

        // 2. pitch1 >= 8 and spineBend >= 6
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH,
                PostureEvaluator.classify(sample(8f, 2f, 0f, 0f, "ngoi_thang", 90f, false)));
        // pitch1 == 8 but spineBend < 6 -> upright
        assertEquals(PostureEvaluator.Category.UPRIGHT,
                PostureEvaluator.classify(sample(8f, 2.5f, 0f, 0f, "ngoi_thang", 90f, false)));

        // 3. |roll1| >= 10 (+ left, - right)
        assertEquals(PostureEvaluator.Category.LEAN_LEFT,
                PostureEvaluator.classify(sample(2f, 1f, 10f, 0f, "ngoi_thang", 90f, false)));
        assertEquals(PostureEvaluator.Category.LEAN_RIGHT,
                PostureEvaluator.classify(sample(2f, 1f, -10f, 0f, "ngoi_thang", 90f, false)));

        // 4. AI >= 70% bad vs < 70% safe
        assertEquals(PostureEvaluator.Category.FORWARD_SLOUCH,
                PostureEvaluator.classify(sample(5f, 2f, 1f, 0f, "cui_truoc", 70f, false)));
        assertEquals(PostureEvaluator.Category.LEAN_LEFT,
                PostureEvaluator.classify(sample(2f, 1f, 5f, 0f, "nghieng_trai", 75f, false)));
        assertEquals(PostureEvaluator.Category.LEAN_RIGHT,
                PostureEvaluator.classify(sample(2f, 1f, -5f, 0f, "nghieng_phai", 75f, false)));
        assertEquals(PostureEvaluator.Category.UPRIGHT,
                PostureEvaluator.classify(sample(5f, 2f, 1f, 0f, "cui_truoc", 69.9f, false)));
    }

    @Test public void alertActivatesAfterContinuousFourSecondsAndResetsProperly() {
        PostureEvaluator evaluator = new PostureEvaluator();
        PostureSample bad = sample(15f, 4f, 0f, 0f, "cui_truoc", 95f, false);
        PostureSample good = sample(2f, 1f, 0f, 0f, "ngoi_thang", 95f, false);
        PostureSample moving = sample(15f, 4f, 0f, 0f, "cui_truoc", 95f, true);

        PostureEvaluator.Result r0 = evaluator.evaluate(bad, false, 1000L);
        assertTrue(r0.badPosture);
        assertFalse(r0.alertActive);
        assertEquals(0L, r0.badDurationMs);

        PostureEvaluator.Result r3999 = evaluator.evaluate(bad, false, 4999L);
        assertTrue(r3999.badPosture);
        assertFalse(r3999.alertActive);
        assertEquals(3999L, r3999.badDurationMs);

        PostureEvaluator.Result r4000 = evaluator.evaluate(bad, false, 5000L);
        assertTrue(r4000.badPosture);
        assertTrue(r4000.alertActive);
        assertEquals(4000L, r4000.badDurationMs);

        // Motion pause clears alert and resets continuous duration.
        PostureEvaluator.Result rMove = evaluator.evaluate(moving, false, 5200L);
        assertEquals(PostureEvaluator.Category.MOVING, rMove.category);
        assertFalse(rMove.alertActive);

        PostureEvaluator.Result rRestart = evaluator.evaluate(bad, false, 6000L);
        assertFalse(rRestart.alertActive);
        assertEquals(0L, rRestart.badDurationMs);

        // Sensor error stops alert immediately.
        evaluator.evaluate(bad, false, 10000L);
        PostureEvaluator.Result rErr = evaluator.evaluate(null, true, 10100L);
        assertEquals(PostureEvaluator.Category.SENSOR_ERROR, rErr.category);
        assertFalse(rErr.alertActive);

        // Good posture resets timer.
        evaluator.evaluate(bad, false, 11000L);
        PostureEvaluator.Result rGood = evaluator.evaluate(good, false, 12000L);
        assertEquals(PostureEvaluator.Category.UPRIGHT, rGood.category);
        assertFalse(rGood.alertActive);
    }
}
