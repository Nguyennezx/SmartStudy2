package com.example.smartstudy.study;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.ui.AssignmentEditActivity;
import com.example.smartstudy.assignment.ui.AssignmentListFragment;
import com.example.smartstudy.study.data.StudyRuntimeCheckpoint;
import com.example.smartstudy.study.ui.StudySessionFragment;

/** Màn hình Học tập chứa phân mục Bài tập và Phiên học (Pomodoro). */
public class StudyFragment extends Fragment {
    public static final String REQUEST_OPEN_SESSIONS = "study_open_sessions";
    private static final String STATE_SUB_TAB = "study_sub_tab";
    private static final String TAG_ASSIGNMENTS = "study_assignments_fragment";
    private static final String TAG_SESSIONS = "study_sessions_fragment";
    private static final int TAB_ASSIGNMENTS = 0;
    private static final int TAB_SESSIONS = 1;

    private StudyViewModel mViewModel;
    private View screen;
    private int activeTab = TAB_ASSIGNMENTS;

    public static StudyFragment newInstance() {
        return new StudyFragment();
    }

    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        screen = inflater.inflate(R.layout.fragment_study, container, false);
        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt(STATE_SUB_TAB, TAB_ASSIGNMENTS);
        }

        screen.findViewById(R.id.study_tab_assignments).setOnClickListener(v -> selectTab(TAB_ASSIGNMENTS));
        screen.findViewById(R.id.study_tab_sessions).setOnClickListener(v -> selectTab(TAB_SESSIONS));
        screen.findViewById(R.id.study_add_assignment).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AssignmentEditActivity.class)));

        if (getChildFragmentManager().findFragmentByTag(TAG_ASSIGNMENTS) == null) {
            getChildFragmentManager()
                    .beginTransaction()
                    .replace(R.id.study_assignments_container,
                            AssignmentListFragment.newInstance(), TAG_ASSIGNMENTS)
                    .commit();
        }
        if (getChildFragmentManager().findFragmentByTag(TAG_SESSIONS) == null) {
            getChildFragmentManager()
                    .beginTransaction()
                    .replace(R.id.study_sessions_container,
                            StudySessionFragment.newInstance(), TAG_SESSIONS)
                    .commit();
        }

        renderTabState();
        return screen;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mViewModel = new ViewModelProvider(this).get(StudyViewModel.class);
        getParentFragmentManager().setFragmentResultListener(REQUEST_OPEN_SESSIONS,
                getViewLifecycleOwner(), (key, result) -> {
                    if (!consumePendingAssignmentLaunchIfAny()) {
                        selectTab(TAB_SESSIONS);
                    }
                });
    }

    @Override
    public void onResume() {
        super.onResume();
        consumePendingAssignmentLaunchIfAny();
    }

    private boolean consumePendingAssignmentLaunchIfAny() {
        if (!isAdded()) {
            return false;
        }
        StudyRuntimeCheckpoint.PendingAssignmentLaunch pending =
                StudyRuntimeCheckpoint.consumePendingAssignmentLaunch(requireContext());
        if (pending == null) {
            return false;
        }
        openPomodoroForAssignment(pending.assignmentId, pending.subjectId, pending.goalTitle);
        return true;
    }

    private void selectTab(int tab) {
        if (activeTab == tab) {
            return;
        }
        activeTab = tab;
        renderTabState();
        if (tab == TAB_ASSIGNMENTS) {
            refreshAssignments();
        } else {
            refreshSessions();
        }
    }

    /** Làm mới danh sách bài tập khi chuyển tab hoặc cập nhật từ Pomodoro. */
    public void refreshAssignments() {
        Fragment assignments = getChildFragmentManager().findFragmentByTag(TAG_ASSIGNMENTS);
        if (assignments instanceof AssignmentListFragment) {
            ((AssignmentListFragment) assignments).refreshNow();
        }
    }

    private void refreshSessions() {
        Fragment sessions = getChildFragmentManager().findFragmentByTag(TAG_SESSIONS);
        if (sessions instanceof StudySessionFragment) {
            ((StudySessionFragment) sessions).refreshNow();
        }
    }

    /** Mở tab Phiên học Pomodoro và điền sẵn môn học cùng tên bài tập làm mục tiêu. */
    public void openPomodoroForAssignment(long subjectId, String goalTitle) {
        openPomodoroForAssignment(0L, subjectId, goalTitle);
    }

    /** Mở tab Phiên học Pomodoro và liên kết bài tập cụ thể để tự bắt đầu và tự hoàn thành khi kết thúc. */
    public void openPomodoroForAssignment(long assignmentId, long subjectId, String goalTitle) {
        activeTab = TAB_SESSIONS;
        renderTabState();
        Fragment sessions = getChildFragmentManager().findFragmentByTag(TAG_SESSIONS);
        if (sessions == null) {
            getChildFragmentManager().executePendingTransactions();
            sessions = getChildFragmentManager().findFragmentByTag(TAG_SESSIONS);
        }
        if (sessions instanceof StudySessionFragment) {
            ((StudySessionFragment) sessions).startPomodoroForAssignment(assignmentId, subjectId, goalTitle);
        }
    }

    private void renderTabState() {
        if (screen == null) {
            return;
        }
        boolean assignmentsMode = activeTab == TAB_ASSIGNMENTS;

        TextView assignmentsTab = screen.findViewById(R.id.study_tab_assignments);
        TextView sessionsTab = screen.findViewById(R.id.study_tab_sessions);
        assignmentsTab.setSelected(assignmentsMode);
        assignmentsTab.setTextColor(ContextCompat.getColor(
                requireContext(), assignmentsMode ? R.color.white : R.color.header_icon));
        sessionsTab.setSelected(!assignmentsMode);
        sessionsTab.setTextColor(ContextCompat.getColor(
                requireContext(), !assignmentsMode ? R.color.white : R.color.header_icon));

        View addButton = screen.findViewById(R.id.study_add_assignment);
        addButton.setVisibility(assignmentsMode ? View.VISIBLE : View.INVISIBLE);
        addButton.setClickable(assignmentsMode);
        addButton.setFocusable(assignmentsMode);
        addButton.setImportantForAccessibility(assignmentsMode
                ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        screen.findViewById(R.id.study_assignments_container)
                .setVisibility(assignmentsMode ? View.VISIBLE : View.GONE);
        screen.findViewById(R.id.study_sessions_container)
                .setVisibility(assignmentsMode ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_SUB_TAB, activeTab);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onDestroyView() {
        screen = null;
        super.onDestroyView();
    }
}
