package com.example.smartstudy.study.statistics;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.study.data.StudyRules;
import com.example.smartstudy.study.data.StudySession;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Fragment thống kê bài tập và phiên học gắn vào tab Học tập của màn hình Thống kê. */
public final class StudyStatisticsFragment extends Fragment {
    private static final String STATE_RANGE = "study_stat_range_mode";
    private static final String STATE_HISTORY_PAGE = "study_stat_history_page";
    private static final int HISTORY_PAGE_SIZE = 5;

    private static final int COLOR_TAB_ACTIVE_BG = 0xFF5E6FF3;
    private static final int COLOR_TAB_INACTIVE_BG = 0x00000000;
    private static final int COLOR_TAB_ACTIVE_FG = 0xFFFFFFFF;
    private static final int COLOR_TAB_INACTIVE_FG = 0xFF4A5472;
    private static final int COLOR_TITLE = 0xFF191D3D;
    private static final int COLOR_SUBTITLE = 0xFF68728F;
    private static final int COLOR_TRACK = 0xFFE9EEF8;

    private static final Locale VI_LOCALE = new Locale("vi", "VN");
    private static final DateTimeFormatter SHORT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM · HH:mm", VI_LOCALE);
    private static final DateTimeFormatter FULL_DATE_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm, dd/MM/yyyy", VI_LOCALE);

    private StudyStatisticsViewModel viewModel;
    private View screen;
    private int savedRange = StudyStatisticsRules.RANGE_WEEK;
    private int historyPage = 0;
    private StudyStatisticsSnapshot latestSnapshot;
    private AlertDialog activeDialog;

    public static StudyStatisticsFragment newInstance() {
        return new StudyStatisticsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        screen = inflater.inflate(R.layout.fragment_study_statistics, container, false);
        if (savedInstanceState != null) {
            savedRange = savedInstanceState.getInt(STATE_RANGE, StudyStatisticsRules.RANGE_WEEK);
            historyPage = Math.max(0, savedInstanceState.getInt(STATE_HISTORY_PAGE, 0));
        }

        screen.findViewById(R.id.study_stat_range_today).setOnClickListener(v -> {
            historyPage = 0;
            viewModel.setRangeMode(StudyStatisticsRules.RANGE_TODAY);
        });
        screen.findViewById(R.id.study_stat_range_week).setOnClickListener(v -> {
            historyPage = 0;
            viewModel.setRangeMode(StudyStatisticsRules.RANGE_WEEK);
        });
        screen.findViewById(R.id.study_stat_range_all).setOnClickListener(v -> {
            historyPage = 0;
            viewModel.setRangeMode(StudyStatisticsRules.RANGE_ALL);
        });
        screen.findViewById(R.id.study_stat_history_prev).setOnClickListener(v -> {
            if (latestSnapshot != null && historyPage > 0) {
                historyPage--;
                renderHistory(latestSnapshot);
            }
        });
        screen.findViewById(R.id.study_stat_history_next).setOnClickListener(v -> {
            if (latestSnapshot != null) {
                int totalPages = (latestSnapshot.historyItems.size() + HISTORY_PAGE_SIZE - 1)
                        / HISTORY_PAGE_SIZE;
                if (historyPage + 1 < totalPages) {
                    historyPage++;
                    renderHistory(latestSnapshot);
                }
            }
        });
        screen.findViewById(R.id.study_stat_status).setOnClickListener(v -> viewModel.reload());

        return screen;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(StudyStatisticsViewModel.class);
        if (savedInstanceState != null) {
            viewModel.setRangeMode(savedRange);
        }
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshNow();
    }

    public void refreshNow() {
        if (viewModel != null) {
            viewModel.reload();
        }
    }

    private void render(StudyStatisticsViewModel.UiState state) {
        if (screen == null || state == null) {
            return;
        }
        savedRange = state.rangeMode;
        renderRangeTabs(state.rangeMode);

        TextView statusView = screen.findViewById(R.id.study_stat_status);
        if (!state.error.isEmpty()) {
            statusView.setText(state.error);
            statusView.setTextColor(ContextCompat.getColor(
                    requireContext(), R.color.header_notification_dot));
            statusView.setVisibility(View.VISIBLE);
        } else if (state.loading && state.snapshot == null) {
            statusView.setText(R.string.study_stat_loading);
            statusView.setTextColor(COLOR_SUBTITLE);
            statusView.setVisibility(View.VISIBLE);
        } else {
            statusView.setVisibility(View.GONE);
        }

        if (state.snapshot == null) {
            return;
        }
        renderAssignments(state.snapshot);
        renderOverview(state.snapshot);
        renderDailyBars(state.snapshot);
        renderSubjects(state.snapshot);
        renderHistory(state.snapshot);
    }

    private void renderRangeTabs(int mode) {
        styleRangeButton(screen.findViewById(R.id.study_stat_range_today),
                mode == StudyStatisticsRules.RANGE_TODAY);
        styleRangeButton(screen.findViewById(R.id.study_stat_range_week),
                mode == StudyStatisticsRules.RANGE_WEEK);
        styleRangeButton(screen.findViewById(R.id.study_stat_range_all),
                mode == StudyStatisticsRules.RANGE_ALL);
    }

    private static void styleRangeButton(MaterialButton button, boolean selected) {
        button.setBackgroundTintList(ColorStateList.valueOf(
                selected ? COLOR_TAB_ACTIVE_BG : COLOR_TAB_INACTIVE_BG));
        button.setTextColor(selected ? COLOR_TAB_ACTIVE_FG : COLOR_TAB_INACTIVE_FG);
    }

    private void renderAssignments(StudyStatisticsSnapshot snapshot) {
        int total = snapshot.totalAssignments();
        int percent = snapshot.assignmentCompletionPercent();
        ((TextView) screen.findViewById(R.id.study_stat_assignments_percent))
                .setText(getString(R.string.study_stat_assignments_percent, percent));
        ((TextView) screen.findViewById(R.id.study_stat_assignments_fraction))
                .setText(getString(R.string.study_stat_assignments_fraction, snapshot.doneCount, total));

        LinearProgressIndicator progress = screen.findViewById(R.id.study_stat_assignments_progress);
        progress.setProgress(percent);

        List<StudyBarChartView.BarEntry> chartEntries = new ArrayList<>(4);
        chartEntries.add(new StudyBarChartView.BarEntry(
                getString(R.string.study_stat_assignments_todo),
                snapshot.todoCount,
                String.valueOf(snapshot.todoCount),
                0xFF94A3B8,
                false));
        chartEntries.add(new StudyBarChartView.BarEntry(
                getString(R.string.study_stat_assignments_in_progress),
                snapshot.inProgressCount,
                String.valueOf(snapshot.inProgressCount),
                0xFF5E6FF3,
                snapshot.inProgressCount > 0));
        chartEntries.add(new StudyBarChartView.BarEntry(
                getString(R.string.study_stat_assignments_done),
                snapshot.doneCount,
                String.valueOf(snapshot.doneCount),
                0xFF2C7A5B,
                snapshot.doneCount > 0));
        chartEntries.add(new StudyBarChartView.BarEntry(
                getString(R.string.study_stat_assignments_overdue),
                snapshot.overdueCount,
                String.valueOf(snapshot.overdueCount),
                0xFFE5484D,
                snapshot.overdueCount > 0));
        StudyBarChartView barChart = screen.findViewById(R.id.study_stat_assignments_bar_chart);
        barChart.setData(chartEntries, 0f, 0f, null, "0");

        TextView emptyView = screen.findViewById(R.id.study_stat_assignments_empty);
        View detailsView = screen.findViewById(R.id.study_stat_assignments_details);
        if (total == 0) {
            emptyView.setVisibility(View.VISIBLE);
            detailsView.setVisibility(View.GONE);
            return;
        }
        emptyView.setVisibility(View.GONE);
        detailsView.setVisibility(View.VISIBLE);

        ((TextView) screen.findViewById(R.id.study_stat_assignments_upcoming))
                .setText(getString(R.string.study_stat_assignments_upcoming, snapshot.upcomingCount));
        ((TextView) screen.findViewById(R.id.study_stat_assignments_priority))
                .setText(getString(
                        R.string.study_stat_assignments_priority_summary,
                        snapshot.highOpenCount,
                        snapshot.mediumOpenCount,
                        snapshot.lowOpenCount));

        View subjectHeading = screen.findViewById(R.id.study_stat_assignments_subject_heading);
        LinearLayout subjectContainer = screen.findViewById(R.id.study_stat_assignments_subject_list);
        subjectContainer.removeAllViews();

        if (snapshot.assignmentBySubject.isEmpty()) {
            subjectHeading.setVisibility(View.GONE);
            subjectContainer.setVisibility(View.GONE);
            return;
        }
        subjectHeading.setVisibility(View.VISIBLE);
        subjectContainer.setVisibility(View.VISIBLE);

        for (StudyStatisticsSnapshot.AssignmentSubjectStat item : snapshot.assignmentBySubject) {
            int pct = StudyStatisticsRules.percent(item.doneCount, item.totalCount);
            String label = item.archived
                    ? getString(R.string.study_stat_subject_archived, item.subjectName)
                    : item.subjectName;
            String meta = item.overdueCount > 0
                    ? getString(
                            R.string.study_stat_assignments_subject_meta_overdue,
                            item.doneCount,
                            item.totalCount,
                            pct,
                            item.overdueCount)
                    : getString(
                            R.string.study_stat_assignments_subject_meta,
                            item.doneCount,
                            item.totalCount,
                            pct);
            int metaColor = item.overdueCount > 0
                    ? ContextCompat.getColor(requireContext(), R.color.header_notification_dot)
                    : COLOR_SUBTITLE;
            addSubjectProgressRow(
                    subjectContainer,
                    label,
                    meta,
                    metaColor,
                    parseColorSafe(item.colorHex),
                    pct);
        }
    }

    private void renderOverview(StudyStatisticsSnapshot snapshot) {
        TextView totalFocusView = screen.findViewById(R.id.study_stat_total_focus);
        TextView goalTextView = screen.findViewById(R.id.study_stat_goal_text);
        TextView goalPercentView = screen.findViewById(R.id.study_stat_goal_percent);
        LinearProgressIndicator goalBar = screen.findViewById(R.id.study_stat_goal_progress);
        TextView sessionsView = screen.findViewById(R.id.study_stat_sessions_summary);

        totalFocusView.setText(StudyRules.formatDurationMinutes(clampInt(snapshot.totalFocusSeconds)));

        int goalPercent;
        if (snapshot.rangeMode == StudyStatisticsRules.RANGE_TODAY) {
            goalTextView.setText(getString(
                    R.string.study_stat_goal_today,
                    StudyRules.formatDurationMinutes(clampInt(snapshot.totalFocusSeconds)),
                    StudyRules.formatDurationMinutes(clampInt(snapshot.rangeGoalSeconds))));
            goalPercent = StudyStatisticsRules.percent(snapshot.totalFocusSeconds, snapshot.rangeGoalSeconds);
        } else if (snapshot.rangeMode == StudyStatisticsRules.RANGE_WEEK) {
            goalTextView.setText(getString(
                    R.string.study_stat_goal_week,
                    StudyRules.formatDurationMinutes(clampInt(snapshot.totalFocusSeconds)),
                    StudyRules.formatDurationMinutes(clampInt(snapshot.rangeGoalSeconds))));
            goalPercent = StudyStatisticsRules.percent(snapshot.totalFocusSeconds, snapshot.rangeGoalSeconds);
        } else {
            goalTextView.setText(getString(
                    R.string.study_stat_goal_all,
                    snapshot.dailyGoalMinutes,
                    StudyRules.formatDurationMinutes(clampInt(snapshot.todayFocusSeconds))));
            goalPercent = StudyStatisticsRules.percent(snapshot.todayFocusSeconds, snapshot.rangeGoalSeconds);
        }
        goalPercentView.setText(getString(R.string.study_stat_percent, goalPercent));
        goalBar.setProgress(goalPercent);

        sessionsView.setText(getString(
                R.string.study_stat_sessions_summary,
                snapshot.totalSessions,
                snapshot.completedSessions,
                snapshot.cancelledSessions,
                snapshot.interruptedSessions));
    }

    private void renderDailyBars(StudyStatisticsSnapshot snapshot) {
        StudyBarChartView barChart = screen.findViewById(R.id.study_stat_daily_bar_chart);
        TextView emptyView = screen.findViewById(R.id.study_stat_daily_empty);

        long maxSeconds = 0L;
        for (StudyStatisticsRules.DailyPoint p : snapshot.lastSevenDays) {
            if (p.focusSeconds > maxSeconds) {
                maxSeconds = p.focusSeconds;
            }
        }

        List<StudyBarChartView.BarEntry> entries = new ArrayList<>(snapshot.lastSevenDays.size());
        int lastIndex = snapshot.lastSevenDays.size() - 1;
        for (int i = 0; i < snapshot.lastSevenDays.size(); i++) {
            StudyStatisticsRules.DailyPoint point = snapshot.lastSevenDays.get(i);
            boolean isToday = i == lastIndex;
            entries.add(new StudyBarChartView.BarEntry(
                    point.shortLabel,
                    point.focusSeconds,
                    StudyStatisticsRules.formatShortDurationForBar(point.focusSeconds),
                    isToday ? 0xFF5E6FF3 : 0xFF88B6F6,
                    isToday));
        }

        long dailyGoalSeconds = snapshot.dailyGoalMinutes * 60L;
        long scaleMax = StudyStatisticsRules.computeGoalReferenceScale(maxSeconds, dailyGoalSeconds);
        boolean showGoalLine = maxSeconds > 0L && dailyGoalSeconds > 0L && dailyGoalSeconds <= scaleMax;
        barChart.setData(
                entries,
                scaleMax,
                showGoalLine ? dailyGoalSeconds : 0f,
                showGoalLine ? getString(R.string.study_stat_daily_goal_line, snapshot.dailyGoalMinutes) : null,
                "—");

        emptyView.setVisibility(maxSeconds <= 0L ? View.VISIBLE : View.GONE);
    }

    private void renderSubjects(StudyStatisticsSnapshot snapshot) {
        LinearLayout container = screen.findViewById(R.id.study_stat_subject_list);
        TextView emptyView = screen.findViewById(R.id.study_stat_subject_empty);
        container.removeAllViews();

        if (snapshot.studyBySubject.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            return;
        }
        emptyView.setVisibility(View.GONE);

        long totalDenominator = 0L;
        for (StudyStatisticsSnapshot.StudySubjectStat stat : snapshot.studyBySubject) {
            totalDenominator += stat.focusSeconds;
        }

        for (StudyStatisticsSnapshot.StudySubjectStat stat : snapshot.studyBySubject) {
            int pct = StudyStatisticsRules.percent(stat.focusSeconds, totalDenominator);
            String label = stat.archived
                    ? getString(R.string.study_stat_subject_archived, stat.subjectName)
                    : stat.subjectName;
            String meta = getString(
                    R.string.study_stat_subject_meta,
                    StudyRules.formatDurationMinutes(clampInt(stat.focusSeconds)),
                    pct,
                    stat.sessionCount);
            addSubjectProgressRow(
                    container,
                    label,
                    meta,
                    COLOR_SUBTITLE,
                    parseColorSafe(stat.colorHex),
                    pct);
        }
    }

    private void addSubjectProgressRow(
            LinearLayout container,
            String name,
            String meta,
            int metaColor,
            int barColor,
            int percent) {
        float density = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = Math.round(10 * density);
        row.setLayoutParams(rowParams);

        LinearLayout top = new LinearLayout(requireContext());
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(requireContext());
        dot.setBackgroundResource(R.drawable.bg_subject_color);
        applyDotTint(dot, barColor);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(
                Math.round(9 * density), Math.round(9 * density));
        dotParams.setMarginEnd(Math.round(8 * density));
        top.addView(dot, dotParams);

        TextView nameView = new TextView(requireContext());
        nameView.setTextColor(COLOR_TITLE);
        nameView.setTextSize(13f);
        nameView.setText(name);
        top.addView(nameView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView metaView = new TextView(requireContext());
        metaView.setTextColor(metaColor);
        metaView.setTextSize(12f);
        metaView.setText(meta);
        top.addView(metaView);
        row.addView(top);

        LinearProgressIndicator bar = new LinearProgressIndicator(requireContext());
        bar.setMax(100);
        bar.setProgress(percent);
        bar.setTrackThickness(Math.round(8 * density));
        bar.setTrackCornerRadius(Math.round(4 * density));
        bar.setTrackColor(COLOR_TRACK);
        bar.setIndicatorColor(barColor);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barParams.topMargin = Math.round(6 * density);
        row.addView(bar, barParams);

        container.addView(row);
    }

    private void renderHistory(StudyStatisticsSnapshot snapshot) {
        latestSnapshot = snapshot;
        LinearLayout container = screen.findViewById(R.id.study_stat_history_list);
        TextView emptyView = screen.findViewById(R.id.study_stat_history_empty);
        View pagerView = screen.findViewById(R.id.study_stat_history_pager);
        View prevButton = screen.findViewById(R.id.study_stat_history_prev);
        View nextButton = screen.findViewById(R.id.study_stat_history_next);
        TextView pageInfoView = screen.findViewById(R.id.study_stat_history_page_info);
        container.removeAllViews();

        if (snapshot.historyItems.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            pagerView.setVisibility(View.GONE);
            return;
        }
        emptyView.setVisibility(View.GONE);

        int total = snapshot.historyItems.size();
        int totalPages = (total + HISTORY_PAGE_SIZE - 1) / HISTORY_PAGE_SIZE;
        historyPage = Math.max(0, Math.min(historyPage, totalPages - 1));
        int start = historyPage * HISTORY_PAGE_SIZE;
        int end = Math.min(total, start + HISTORY_PAGE_SIZE);

        float density = getResources().getDisplayMetrics().density;
        TypedValue ripple = new TypedValue();
        requireContext().getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, ripple, true);

        for (int i = start; i < end; i++) {
            StudyStatisticsSnapshot.SessionHistoryItem item = snapshot.historyItems.get(i);
            if (i > start) {
                View divider = new View(requireContext());
                divider.setBackgroundColor(0xFFE9ECF5);
                container.addView(divider, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.max(1, Math.round(density))));
            }

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.VERTICAL);
            row.setMinimumHeight(Math.round(48 * density));
            int padV = Math.round(10 * density);
            row.setPadding(0, padV, 0, padV);
            row.setClickable(true);
            row.setFocusable(true);
            row.setBackgroundResource(ripple.resourceId);

            TextView titleView = new TextView(requireContext());
            titleView.setTextColor(COLOR_TITLE);
            titleView.setTextSize(14f);
            String subjectLabel = item.archived
                    ? getString(R.string.study_stat_subject_archived, item.subjectName)
                    : item.subjectName;
            titleView.setText(subjectLabel + (item.goal == null ? "" : " — " + item.goal));

            String when = formatTimestamp(item.startedAtMs, snapshot.zone, SHORT_DATE_FORMAT);
            String modeLabel = StudySession.MODE_POMODORO.equals(item.mode)
                    ? getString(R.string.study_mode_pomodoro)
                    : getString(R.string.study_mode_free);
            String statusLabel = statusText(item.status);

            TextView metaView = new TextView(requireContext());
            metaView.setTextColor(COLOR_SUBTITLE);
            metaView.setTextSize(12f);
            metaView.setText(getString(
                    R.string.study_stat_history_meta,
                    when,
                    modeLabel,
                    StudyRules.formatDurationMinutes(item.focusSeconds),
                    statusLabel));

            row.addView(titleView);
            row.addView(metaView);
            row.setOnClickListener(v -> showSessionDetails(item, snapshot.zone));
            container.addView(row);
        }

        if (totalPages > 1) {
            pagerView.setVisibility(View.VISIBLE);
            pageInfoView.setText(getString(R.string.study_stat_page_indicator, historyPage + 1, totalPages));
            boolean canPrev = historyPage > 0;
            boolean canNext = historyPage + 1 < totalPages;
            prevButton.setEnabled(canPrev);
            prevButton.setAlpha(canPrev ? 1f : 0.45f);
            nextButton.setEnabled(canNext);
            nextButton.setAlpha(canNext ? 1f : 0.45f);
        } else {
            pagerView.setVisibility(View.GONE);
        }
    }

    private void showSessionDetails(
            StudyStatisticsSnapshot.SessionHistoryItem item, ZoneId zone) {
        dismissDialog();
        String subjectLabel = item.archived
                ? getString(R.string.study_stat_subject_archived, item.subjectName)
                : item.subjectName;
        String modeLabel = StudySession.MODE_POMODORO.equals(item.mode)
                ? getString(R.string.study_mode_pomodoro)
                : getString(R.string.study_mode_free);
        String started = formatTimestamp(item.startedAtMs, zone, FULL_DATE_FORMAT);
        String ended = item.endedAtMs == null
                ? getString(R.string.study_stat_detail_not_ended)
                : formatTimestamp(item.endedAtMs, zone, FULL_DATE_FORMAT);
        String goal = item.goal == null || item.goal.isEmpty()
                ? getString(R.string.study_stat_detail_no_goal)
                : item.goal;

        String body = getString(
                R.string.study_stat_detail_body,
                subjectLabel,
                modeLabel,
                statusText(item.status),
                started,
                ended,
                goal,
                StudyRules.formatDurationMinutes(item.focusSeconds));

        activeDialog = new AlertDialog.Builder(
                new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject))
                .setTitle(subjectLabel)
                .setMessage(body)
                .setPositiveButton(R.string.study_stat_close, null)
                .show();
    }

    private String statusText(String status) {
        if (StudySession.STATUS_COMPLETED.equals(status)) {
            return getString(R.string.study_stat_status_completed);
        }
        if (StudySession.STATUS_INTERRUPTED.equals(status)) {
            return getString(R.string.study_stat_status_interrupted);
        }
        if (StudySession.STATUS_RUNNING.equals(status)) {
            return getString(R.string.study_stat_status_running);
        }
        if (StudySession.STATUS_PAUSED.equals(status)) {
            return getString(R.string.study_stat_status_paused);
        }
        return getString(R.string.study_stat_status_cancelled);
    }

    private static String formatTimestamp(Long epochMs, ZoneId zone, DateTimeFormatter formatter) {
        if (epochMs == null) {
            return "-";
        }
        return Instant.ofEpochMilli(epochMs).atZone(zone).format(formatter);
    }

    private static int clampInt(long value) {
        if (value <= 0L) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, value);
    }

    private static int parseColorSafe(String colorHex) {
        try {
            return Color.parseColor(colorHex);
        } catch (Exception ignored) {
            return Color.parseColor("#5E6FF3");
        }
    }

    private static void applyDotTint(View dotView, int color) {
        Drawable bg = dotView.getBackground();
        if (bg instanceof GradientDrawable) {
            GradientDrawable mutated = (GradientDrawable) bg.mutate();
            mutated.setColor(color);
            dotView.setBackground(mutated);
        } else {
            dotView.setBackgroundColor(color);
        }
    }

    private void dismissDialog() {
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_RANGE, savedRange);
        outState.putInt(STATE_HISTORY_PAGE, historyPage);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onPause() {
        dismissDialog();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        dismissDialog();
        screen = null;
        super.onDestroyView();
    }
}
