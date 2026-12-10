package com.example.smartstudy.study.data;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StudyRulesTest {

    @Test
    public void validateSettings_acceptsValidBoundaries() {
        StudyRules.validateSettings(1, 1, 1, 1, 1);
        StudyRules.validateSettings(240, 60, 120, 12, 1440);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validateSettings_rejectsOutOfRangeFocus() {
        StudyRules.validateSettings(241, 5, 15, 4, 120);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validateSettings_rejectsOutOfRangeDailyGoal() {
        StudyRules.validateSettings(25, 5, 15, 4, 0);
    }

    @Test
    public void validateStartInput_allowsOptionalGeneralSubject() {
        StudyRules.validateStartInput(
                StudyRules.SUBJECT_GENERAL_UNSPECIFIED, StudySession.MODE_POMODORO, 1500);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validateStartInput_rejectsNegativeSubject() {
        StudyRules.validateStartInput(-1L, StudySession.MODE_POMODORO, 1500);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validateStartInput_rejectsInvalidMode() {
        StudyRules.validateStartInput(1L, "invalid_mode", 1500);
    }

    @Test
    public void validatePostureBounds_allowsValidWithoutDeviceAndRejectsInvalid() {
        StudyRules.validatePostureBounds(null, 100, 0, 0);
        StudyRules.validatePostureBounds(5L, 100, 80, 70);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validatePostureBounds_rejectsTrackedWithoutDevice() {
        StudyRules.validatePostureBounds(null, 100, 10, 0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void validatePostureBounds_rejectsCorrectGreaterThanTracked() {
        StudyRules.validatePostureBounds(2L, 100, 50, 60);
    }

    @Test
    public void advancePomodoro_accumulatesOnlyDuringFocusAndTransitionsToBreaks() {
        // 1) Đang ở FOCUS còn 10s, trôi qua 10s -> chuyển sang SHORT_BREAK (chu kỳ 1/2), focus +10s
        StudyRules.TimerAdvanceResult afterFirstFocus = StudyRules.advancePomodoro(
                StudyRules.PomodoroPhase.FOCUS, 10, 0, 10, 25, 5, 15, 2);
        assertEquals(StudyRules.PomodoroPhase.SHORT_BREAK, afterFirstFocus.nextPhase);
        assertEquals(5, afterFirstFocus.nextPhaseRemainingSeconds);
        assertEquals(10, afterFirstFocus.addedFocusSeconds);
        assertEquals(1, afterFirstFocus.completedFocusBlocks);
        assertTrue(afterFirstFocus.phaseTransitioned);

        // 2) Đang ở SHORT_BREAK còn 5s, trôi qua 4s -> vẫn nghỉ, KHÔNG cộng vào focus_seconds
        StudyRules.TimerAdvanceResult duringBreak = StudyRules.advancePomodoro(
                StudyRules.PomodoroPhase.SHORT_BREAK, 5, 1, 4, 25, 5, 15, 2);
        assertEquals(StudyRules.PomodoroPhase.SHORT_BREAK, duringBreak.nextPhase);
        assertEquals(1, duringBreak.nextPhaseRemainingSeconds);
        assertEquals(0, duringBreak.addedFocusSeconds);
        assertFalse(duringBreak.phaseTransitioned);

        // 3) Hết chu kỳ 2/2 -> chuyển sang LONG_BREAK
        StudyRules.TimerAdvanceResult afterSecondFocus = StudyRules.advancePomodoro(
                StudyRules.PomodoroPhase.FOCUS, 3, 1, 3, 25, 5, 15, 2);
        assertEquals(StudyRules.PomodoroPhase.LONG_BREAK, afterSecondFocus.nextPhase);
        assertEquals(15, afterSecondFocus.nextPhaseRemainingSeconds);
        assertEquals(3, afterSecondFocus.addedFocusSeconds);
        assertEquals(2, afterSecondFocus.completedFocusBlocks);
        assertTrue(afterSecondFocus.phaseTransitioned);
    }

    @Test
    public void skipBreak_resetsToFocusWithoutAddingFocusSeconds() {
        StudyRules.TimerAdvanceResult skipped = StudyRules.skipBreak(1500, 2);
        assertEquals(StudyRules.PomodoroPhase.FOCUS, skipped.nextPhase);
        assertEquals(1500, skipped.nextPhaseRemainingSeconds);
        assertEquals(0, skipped.addedFocusSeconds);
        assertEquals(2, skipped.completedFocusBlocks);
        assertTrue(skipped.phaseTransitioned);
    }

    @Test
    public void formattingAndProgress_behaveAsExpected() {
        assertEquals("25:00", StudyRules.formatClock(1500));
        assertEquals("01:05:09", StudyRules.formatClock(3909));
        assertEquals(0, StudyRules.progressPercent(0, 1500));
        assertEquals(50, StudyRules.progressPercent(750, 1500));
        assertEquals(100, StudyRules.progressPercent(2000, 1500));
    }
}
