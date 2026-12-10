package com.example.smartstudy.study.data;

import androidx.annotation.NonNull;

/** Cấu hình thời lượng Pomodoro và mục tiêu học tập hằng ngày trong bảng app_settings. */
public final class StudySettings {
    public static final int DEFAULT_FOCUS_MINUTES = 25;
    public static final int DEFAULT_SHORT_BREAK_MINUTES = 5;
    public static final int DEFAULT_LONG_BREAK_MINUTES = 15;
    public static final int DEFAULT_CYCLES_BEFORE_LONG_BREAK = 4;
    public static final int DEFAULT_DAILY_GOAL_MINUTES = 120;
    public static final String DEFAULT_TIME_ZONE_ID = "Asia/Ho_Chi_Minh";

    private final int focusMinutes;
    private final int shortBreakMinutes;
    private final int longBreakMinutes;
    private final int cyclesBeforeLongBreak;
    private final int dailyGoalMinutes;
    @NonNull
    private final String timeZoneId;

    public StudySettings(
            int focusMinutes,
            int shortBreakMinutes,
            int longBreakMinutes,
            int cyclesBeforeLongBreak,
            int dailyGoalMinutes,
            @NonNull String timeZoneId) {
        this.focusMinutes = focusMinutes;
        this.shortBreakMinutes = shortBreakMinutes;
        this.longBreakMinutes = longBreakMinutes;
        this.cyclesBeforeLongBreak = cyclesBeforeLongBreak;
        this.dailyGoalMinutes = dailyGoalMinutes;
        this.timeZoneId = timeZoneId;
    }

    public static StudySettings defaults() {
        return new StudySettings(
                DEFAULT_FOCUS_MINUTES,
                DEFAULT_SHORT_BREAK_MINUTES,
                DEFAULT_LONG_BREAK_MINUTES,
                DEFAULT_CYCLES_BEFORE_LONG_BREAK,
                DEFAULT_DAILY_GOAL_MINUTES,
                DEFAULT_TIME_ZONE_ID);
    }

    public int getFocusMinutes() {
        return focusMinutes;
    }

    public int getShortBreakMinutes() {
        return shortBreakMinutes;
    }

    public int getLongBreakMinutes() {
        return longBreakMinutes;
    }

    public int getCyclesBeforeLongBreak() {
        return cyclesBeforeLongBreak;
    }

    public int getDailyGoalMinutes() {
        return dailyGoalMinutes;
    }

    @NonNull
    public String getTimeZoneId() {
        return timeZoneId;
    }

    public int getFocusBlockSeconds() {
        return focusMinutes * 60;
    }

    public int getShortBreakSeconds() {
        return shortBreakMinutes * 60;
    }

    public int getLongBreakSeconds() {
        return longBreakMinutes * 60;
    }
}
