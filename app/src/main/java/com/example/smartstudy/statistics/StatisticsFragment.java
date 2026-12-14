package com.example.smartstudy.statistics;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.smartstudy.R;
import com.example.smartstudy.statistics.data.PostureStatsCalculator;
import com.example.smartstudy.statistics.ui.PostureBarChartView;
import com.example.smartstudy.statistics.ui.PostureDonutView;
import com.example.smartstudy.statistics.ui.PostureSessionAdapter;
import com.example.smartstudy.study.statistics.StudyStatisticsFragment;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public class StatisticsFragment extends Fragment {
    private static final String STATE_SHOW_POSTURE = "statistics.showPosture";
    private static final String TAG_STUDY_STATS = "statistics.studyFragment";
    private static final int COLOR_TAB_ACTIVE_BG = 0xFF5E6FF3;
    private static final int COLOR_TAB_INACTIVE_BG = 0x00000000;
    private static final int COLOR_TAB_ACTIVE_FG = 0xFFFFFFFF;
    private static final int COLOR_TAB_INACTIVE_FG = 0xFF4A5472;
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd/MM");

    private StatisticsViewModel mViewModel;
    private PostureSessionAdapter sessionAdapter;
    private boolean showPostureTab = true;

    public static StatisticsFragment newInstance() {
        return new StatisticsFragment();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_statistics, container, false);
    }

    // Khởi tạo màn hình Thống kê: gắn RecyclerView lịch sử phiên, nhúng tab Học tập và lắng nghe LiveData Tư thế.
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mViewModel = new ViewModelProvider(this).get(StatisticsViewModel.class);
        if (savedInstanceState != null) {
            showPostureTab = savedInstanceState.getBoolean(STATE_SHOW_POSTURE, true);
        }

        RecyclerView sessionList = view.findViewById(R.id.statistics_session_list);
        sessionAdapter = new PostureSessionAdapter();
        sessionList.setLayoutManager(new LinearLayoutManager(requireContext()));
        sessionList.setAdapter(sessionAdapter);
        sessionList.addItemDecoration(new DividerItemDecoration(
                requireContext(), DividerItemDecoration.VERTICAL));

        if (getChildFragmentManager().findFragmentByTag(TAG_STUDY_STATS) == null) {
            getChildFragmentManager()
                    .beginTransaction()
                    .replace(R.id.statistics_study_container,
                            StudyStatisticsFragment.newInstance(), TAG_STUDY_STATS)
                    .commit();
        }

        view.findViewById(R.id.statistics_tab_study).setOnClickListener(v -> {
            showPostureTab = false;
            renderTabToggle(view);
            refreshStudyTab();
        });
        view.findViewById(R.id.statistics_tab_posture).setOnClickListener(v -> {
            showPostureTab = true;
            renderTabToggle(view);
            mViewModel.refresh();
        });
        view.findViewById(R.id.statistics_period_picker).setOnClickListener(v -> showPeriodBottomSheet());
        view.findViewById(R.id.statistics_clear_history).setOnClickListener(v -> confirmClearHistory());

        renderTabToggle(view);
        mViewModel.getSelectedPeriod().observe(getViewLifecycleOwner(),
                period -> renderPeriodLabel(view, period));
        mViewModel.getSummary().observe(getViewLifecycleOwner(),
                summary -> renderSummary(view, summary));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mViewModel != null) mViewModel.refresh();
        refreshStudyTab();
    }

    private void refreshStudyTab() {
        Fragment study = getChildFragmentManager().findFragmentByTag(TAG_STUDY_STATS);
        if (study instanceof StudyStatisticsFragment) {
            ((StudyStatisticsFragment) study).refreshNow();
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_SHOW_POSTURE, showPostureTab);
    }

    // Đổi màu 2 nút pill Học tập / Tư thế và ẩn hiện vùng nội dung tương ứng.
    private void renderTabToggle(View view) {
        MaterialButton studyTab = view.findViewById(R.id.statistics_tab_study);
        MaterialButton postureTab = view.findViewById(R.id.statistics_tab_posture);
        styleTabButton(studyTab, !showPostureTab);
        styleTabButton(postureTab, showPostureTab);

        view.findViewById(R.id.statistics_study_container)
                .setVisibility(showPostureTab ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.statistics_posture_container)
                .setVisibility(showPostureTab ? View.VISIBLE : View.GONE);
    }

    private static void styleTabButton(MaterialButton button, boolean selected) {
        int bg = selected ? COLOR_TAB_ACTIVE_BG : COLOR_TAB_INACTIVE_BG;
        int fg = selected ? COLOR_TAB_ACTIVE_FG : COLOR_TAB_INACTIVE_FG;
        button.setBackgroundTintList(ColorStateList.valueOf(bg));
        button.setTextColor(fg);
        button.setIconTint(ColorStateList.valueOf(fg));
    }

    // Cập nhật tên kỳ lọc (VD: Tuần này) và khoảng ngày (VD: 14/12 – 20/12) trên nút chọn thời gian.
    private void renderPeriodLabel(View view, PostureStatsCalculator.Period period) {
        PostureStatsCalculator.Period resolved = period == null
                ? PostureStatsCalculator.Period.THIS_WEEK : period;
        TextView label = view.findViewById(R.id.statistics_period_label);
        label.setText(periodLabelRes(resolved));
        TextView range = view.findViewById(R.id.statistics_period_range);
        range.setText(formatPeriodRange(resolved, LocalDate.now()));
    }

    // Đổ dữ liệu tổng hợp lên biểu đồ Donut, biểu đồ cột, số lần nhắc, thanh phân loại lỗi và danh sách phiên.
    private void renderSummary(View view, PostureStatsCalculator.Summary summary) {
        if (summary == null) return;
        PostureDonutView donut = view.findViewById(R.id.statistics_donut_view);
        donut.setPercent(summary.stablePercent());

        PostureBarChartView barChart = view.findViewById(R.id.statistics_bar_chart);
        barChart.setBuckets(summary.bars);

        TextView alertsView = view.findViewById(R.id.statistics_alert_count);
        alertsView.setText(getString(R.string.stats_alerts_value, summary.alertCount));

        TextView durationView = view.findViewById(R.id.statistics_tracked_duration);
        durationView.setText(PostureStatsCalculator.formatHumanDuration(summary.trackedSeconds));

        // Bad posture breakdown card
        long totalClassifiedBad = summary.forwardSeconds + summary.leftSeconds + summary.rightSeconds;
        View breakdownEmpty = view.findViewById(R.id.statistics_breakdown_empty);
        View breakdownRows = view.findViewById(R.id.statistics_breakdown_rows);
        if (totalClassifiedBad <= 0L) {
            breakdownEmpty.setVisibility(View.VISIBLE);
            breakdownRows.setVisibility(View.GONE);
        } else {
            breakdownEmpty.setVisibility(View.GONE);
            breakdownRows.setVisibility(View.VISIBLE);
            bindBreakdownRow(view, R.id.statistics_forward_value, R.id.statistics_forward_bar,
                    summary.forwardSeconds, totalClassifiedBad);
            bindBreakdownRow(view, R.id.statistics_left_value, R.id.statistics_left_bar,
                    summary.leftSeconds, totalClassifiedBad);
            bindBreakdownRow(view, R.id.statistics_right_value, R.id.statistics_right_bar,
                    summary.rightSeconds, totalClassifiedBad);
        }

        // Recent sessions RecyclerView
        boolean hasSessions = !summary.sessions.isEmpty();
        view.findViewById(R.id.statistics_empty_sessions)
                .setVisibility(hasSessions ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.statistics_session_list)
                .setVisibility(hasSessions ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.statistics_clear_history)
                .setVisibility(hasSessions ? View.VISIBLE : View.GONE);
        sessionAdapter.submitList(summary.sessions);
    }

    // Tính phần trăm và cập nhật 1 dòng trong thẻ phân loại lỗi (Cúi trước / Nghiêng trái / Nghiêng phải).
    private void bindBreakdownRow(View root, int valueId, int barId, long seconds, long total) {
        int pct = total <= 0L ? 0 : Math.max(0, Math.min(100, Math.round(100f * seconds / (float) total)));
        TextView valueView = root.findViewById(valueId);
        valueView.setText(getString(R.string.stats_breakdown_row_value,
                PostureStatsCalculator.formatHumanDuration(seconds), pct));
        LinearProgressIndicator bar = root.findViewById(barId);
        bar.setProgress(pct);
    }

    // Mở hộp thoại BottomSheetDialog để người dùng chọn khoảng thời gian thống kê.
    private void showPeriodBottomSheet() {
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext());
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        View sheetView = inflater.inflate(R.layout.dialog_statistics_period, null);
        LinearLayout container = sheetView.findViewById(R.id.period_options_container);

        PostureStatsCalculator.Period[] periods = new PostureStatsCalculator.Period[]{
                PostureStatsCalculator.Period.THIS_WEEK,
                PostureStatsCalculator.Period.TODAY,
                PostureStatsCalculator.Period.LAST_WEEK,
                PostureStatsCalculator.Period.LAST_30_DAYS
        };
        PostureStatsCalculator.Period current = mViewModel.getSelectedPeriod().getValue();
        if (current == null) current = PostureStatsCalculator.Period.THIS_WEEK;
        LocalDate today = LocalDate.now();
        float density = getResources().getDisplayMetrics().density;

        for (PostureStatsCalculator.Period period : periods) {
            View optionView = inflater.inflate(R.layout.item_statistics_period_option, container, false);
            MaterialCardView card = optionView.findViewById(R.id.period_option_card);
            TextView title = optionView.findViewById(R.id.period_option_title);
            TextView range = optionView.findViewById(R.id.period_option_range);
            View checkBg = optionView.findViewById(R.id.period_option_check_bg);
            View checkIcon = optionView.findViewById(R.id.period_option_check_icon);

            boolean selected = period == current;
            title.setText(periodLabelRes(period));
            range.setText(formatPeriodRange(period, today));

            if (selected) {
                card.setCardBackgroundColor(0xFFEEF1FF);
                card.setStrokeColor(0xFF5E6FF3);
                card.setStrokeWidth(Math.round(1.5f * density));
                title.setTextColor(0xFF3E4EB8);
                range.setTextColor(0xFF5462CF);
                GradientDrawable filledCircle = new GradientDrawable();
                filledCircle.setShape(GradientDrawable.OVAL);
                filledCircle.setColor(0xFF5E6FF3);
                checkBg.setBackground(filledCircle);
                checkIcon.setVisibility(View.VISIBLE);
            } else {
                card.setCardBackgroundColor(0xFFF8FAFE);
                card.setStrokeColor(0xFFE6ECF7);
                card.setStrokeWidth(Math.round(1f * density));
                title.setTextColor(0xFF191D3D);
                range.setTextColor(0xFF68728F);
                GradientDrawable ringCircle = new GradientDrawable();
                ringCircle.setShape(GradientDrawable.OVAL);
                ringCircle.setColor(Color.WHITE);
                ringCircle.setStroke(Math.round(1.5f * density), 0xFFCFD7EA);
                checkBg.setBackground(ringCircle);
                checkIcon.setVisibility(View.GONE);
            }

            card.setOnClickListener(v -> {
                mViewModel.setPeriod(period);
                sheet.dismiss();
            });
            container.addView(optionView);
        }

        sheet.setContentView(sheetView);
        sheet.setOnShowListener(dialogInterface -> {
            View bottomSheet = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });
        sheet.show();
    }

    private String formatPeriodRange(PostureStatsCalculator.Period period, LocalDate today) {
        PostureStatsCalculator.DateRange range = PostureStatsCalculator.rangeFor(period, today);
        if (range.start.equals(range.end)) {
            return SHORT_DATE.format(range.start);
        }
        return SHORT_DATE.format(range.start) + " – " + SHORT_DATE.format(range.end);
    }

    // Hiện hộp thoại xác nhận trước khi xóa sạch lịch sử đo tư thế.
    private void confirmClearHistory() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.stats_clear_confirm_title)
                .setMessage(R.string.stats_clear_confirm_message)
                .setPositiveButton(R.string.stats_clear_confirm_action, (dialog, which) ->
                        mViewModel.clearHistory())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static int periodLabelRes(PostureStatsCalculator.Period period) {
        if (period == null) return R.string.stats_period_this_week;
        switch (period) {
            case TODAY: return R.string.stats_period_today;
            case LAST_WEEK: return R.string.stats_period_last_week;
            case LAST_30_DAYS: return R.string.stats_period_30_days;
            case THIS_WEEK:
            default: return R.string.stats_period_this_week;
        }
    }
}
