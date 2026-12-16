package com.example.smartstudy.study.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.device.ble.BleSession;
import com.example.smartstudy.device.ble.SmartStudyBleClient;
import com.example.smartstudy.schedule.reminder.ReminderCoordinator;
import com.example.smartstudy.study.StudyFragment;
import com.example.smartstudy.study.data.StudyRules;
import com.example.smartstudy.study.data.StudySession;
import com.example.smartstudy.study.data.StudySessionDAO;
import com.example.smartstudy.study.data.StudySettings;
import com.example.smartstudy.study.reminder.PomodoroReminders;
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.ui.SubjectActivity;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Màn hình Phiên học & Pomodoro: hiện form thiết lập trước, bấm Bắt đầu mới hiện vòng tròn đếm giờ. */
public final class StudySessionFragment extends Fragment {
    private static final String STATE_MODE = "study_setup_mode";
    private static final String STATE_SUBJECT_ID = "study_setup_subject_id";
    private static final String STATE_GOAL_TEXT = "study_setup_goal_text";
    private static final String STATE_LAST_ALERT = "study_last_alert_event";
    private static final String STATE_QUOTE_INDEX = "study_quote_index";
    private static final String STATE_RECENT_PAGE = "study_recent_page";
    private static final String STATE_SELECTED_ASSIGNMENT_ID = "study_selected_assignment_id";
    private static final int RECENT_PAGE_SIZE = 5;
    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {});

    private static final int COLOR_FOCUS = Color.parseColor("#6C7EE1");
    private static final int COLOR_SHORT_BREAK = Color.parseColor("#5EA2E0");
    private static final int COLOR_LONG_BREAK = Color.parseColor("#B076E6");
    private static final int COLOR_PAUSED = Color.parseColor("#9297AC");
    private static final int COLOR_ACTIVE_TAB_TEXT = Color.parseColor("#20243A");
    private static final int COLOR_INACTIVE_TAB = Color.parseColor("#9297AC");
    private static final int COLOR_INACTIVE_COUNT = Color.parseColor("#9297AC");

    private static final DateTimeFormatter RECENT_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM · HH:mm", new Locale("vi", "VN"));

    private static final int[] QUOTE_RES_IDS = {
            R.string.study_quote_1,
            R.string.study_quote_2,
            R.string.study_quote_3,
            R.string.study_quote_4,
            R.string.study_quote_5
    };

    private View screen;
    private ScrollView scrollView;
    private StudySessionViewModel viewModel;

    private View heroCard;
    private View phaseTabsRow;
    private TextView focusTabLabel;
    private TextView focusTabCount;
    private View focusTabLine;
    private TextView shortTabLabel;
    private TextView shortTabCount;
    private View shortTabLine;
    private TextView longTabLabel;
    private TextView longTabCount;
    private View longTabLine;

    private PomodoroRingView ringView;
    private TextView timerClockView;
    private View phaseDotView;
    private TextView phasePillText;
    private TextView quoteView;

    private View activeSubjectDot;
    private TextView activeSubjectView;
    private TextView activeGoalView;
    private TextView activeFocusSummaryView;
    private TextView beltStatusView;

    private MaterialButton startButton;
    private MaterialButton pauseResumeButton;
    private MaterialButton finishButton;
    private MaterialButton skipBreakButton;
    private MaterialButton cancelButton;

    private TextView noticeView;
    private TextView todayProgressText;
    private ProgressBar todayProgressBar;
    private View setupCard;
    private Spinner assignmentSpinner;
    private Spinner subjectSpinner;
    private TextView modeSummaryView;
    private EditText goalInput;

    private TextView recentEmptyView;
    private LinearLayout recentListView;
    private View recentPagerView;
    private MaterialButton recentPrevButton;
    private MaterialButton recentNextButton;
    private TextView recentPageInfoView;

    private AlertDialog activeDialog;

    private String selectedMode = StudySession.MODE_POMODORO;
    private long selectedSubjectId = StudyRules.SUBJECT_GENERAL_UNSPECIFIED;
    private long selectedAssignmentId = 0L;
    private boolean suppressSubjectCallback;
    private boolean suppressAssignmentCallback;
    private List<Subject> spinnerSubjects = new ArrayList<>();
    private final List<String> renderedSubjectKeys = new ArrayList<>();
    private List<Assignment> spinnerAssignments = new ArrayList<>();
    private final List<String> renderedAssignmentKeys = new ArrayList<>();
    private int lastHandledAlertEvent;
    private int lastHandledAssignmentSyncVersion;
    private int quoteIndex;
    private Boolean lastActiveState;
    private boolean hasPendingAutoStart;
    private String pendingAutoStartGoal = "";
    private int recentPage = 0;
    private List<StudySession> latestRecentSessions = new ArrayList<>();
    private ZoneId latestZone = ZoneId.of(StudySettings.DEFAULT_TIME_ZONE_ID);

    public static StudySessionFragment newInstance() {
        return new StudySessionFragment();
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        screen = inflater.inflate(R.layout.fragment_study_session, container, false);
        bindViews(screen);

        if (savedInstanceState != null) {
            selectedMode = savedInstanceState.getString(STATE_MODE, StudySession.MODE_POMODORO);
            selectedSubjectId = savedInstanceState.getLong(
                    STATE_SUBJECT_ID, StudyRules.SUBJECT_GENERAL_UNSPECIFIED);
            goalInput.setText(savedInstanceState.getString(STATE_GOAL_TEXT, ""));
            lastHandledAlertEvent = savedInstanceState.getInt(STATE_LAST_ALERT, 0);
            quoteIndex = savedInstanceState.getInt(STATE_QUOTE_INDEX, 0) % QUOTE_RES_IDS.length;
            recentPage = Math.max(0, savedInstanceState.getInt(STATE_RECENT_PAGE, 0));
            selectedAssignmentId = Math.max(0L, savedInstanceState.getLong(STATE_SELECTED_ASSIGNMENT_ID, 0L));
        }

        quoteView.setText(QUOTE_RES_IDS[quoteIndex]);
        setupListeners();
        renderModeSelector(StudySettings.defaults());
        return screen;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(StudySessionViewModel.class);
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
        BleSession.get(requireContext()).getState().observe(getViewLifecycleOwner(), this::renderBeltStatus);
        if (hasPendingAutoStart) {
            hasPendingAutoStart = false;
            String pendingGoal = pendingAutoStartGoal;
            pendingAutoStartGoal = "";
            startPomodoroForAssignment(selectedAssignmentId, selectedSubjectId, pendingGoal);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null) {
            viewModel.refreshData();
        }
    }

    @Override
    public void onStop() {
        if (viewModel != null) {
            viewModel.checkpointIfRunning();
        }
        super.onStop();
    }

    private void bindViews(View root) {
        scrollView = root.findViewById(R.id.study_session_scroll);
        heroCard = root.findViewById(R.id.study_hero_card);
        phaseTabsRow = root.findViewById(R.id.study_phase_tabs_row);
        focusTabLabel = root.findViewById(R.id.study_tab_phase_focus_label);
        focusTabCount = root.findViewById(R.id.study_tab_phase_focus_count);
        focusTabLine = root.findViewById(R.id.study_tab_phase_focus_line);
        shortTabLabel = root.findViewById(R.id.study_tab_phase_short_label);
        shortTabCount = root.findViewById(R.id.study_tab_phase_short_count);
        shortTabLine = root.findViewById(R.id.study_tab_phase_short_line);
        longTabLabel = root.findViewById(R.id.study_tab_phase_long_label);
        longTabCount = root.findViewById(R.id.study_tab_phase_long_count);
        longTabLine = root.findViewById(R.id.study_tab_phase_long_line);

        ringView = root.findViewById(R.id.study_ring_view);
        timerClockView = root.findViewById(R.id.study_timer_clock);
        phaseDotView = root.findViewById(R.id.study_phase_dot);
        phasePillText = root.findViewById(R.id.study_phase_pill_text);
        quoteView = root.findViewById(R.id.study_quote_text);

        activeSubjectDot = root.findViewById(R.id.study_active_subject_dot);
        activeSubjectView = root.findViewById(R.id.study_active_subject);
        activeGoalView = root.findViewById(R.id.study_active_goal);
        activeFocusSummaryView = root.findViewById(R.id.study_active_focus_summary);
        beltStatusView = root.findViewById(R.id.study_belt_status);

        startButton = root.findViewById(R.id.study_start_button);
        pauseResumeButton = root.findViewById(R.id.study_btn_pause_resume);
        finishButton = root.findViewById(R.id.study_btn_finish);
        skipBreakButton = root.findViewById(R.id.study_btn_skip_break);
        cancelButton = root.findViewById(R.id.study_btn_cancel);

        noticeView = root.findViewById(R.id.study_session_notice);
        todayProgressText = root.findViewById(R.id.study_today_progress_text);
        todayProgressBar = root.findViewById(R.id.study_today_progress_bar);
        setupCard = root.findViewById(R.id.study_setup_card);
        assignmentSpinner = root.findViewById(R.id.study_input_assignment);
        subjectSpinner = root.findViewById(R.id.study_input_subject);
        modeSummaryView = root.findViewById(R.id.study_mode_summary);
        goalInput = root.findViewById(R.id.study_input_goal);

        recentEmptyView = root.findViewById(R.id.study_recent_empty);
        recentListView = root.findViewById(R.id.study_recent_list);
        recentPagerView = root.findViewById(R.id.study_recent_pager);
        recentPrevButton = root.findViewById(R.id.study_recent_prev);
        recentNextButton = root.findViewById(R.id.study_recent_next);
        recentPageInfoView = root.findViewById(R.id.study_recent_page_info);
    }

    private void setupListeners() {
        screen.findViewById(R.id.study_tab_phase_focus).setOnClickListener(v ->
                viewModel.switchPhase(StudyRules.PomodoroPhase.FOCUS));
        screen.findViewById(R.id.study_tab_phase_short).setOnClickListener(v ->
                viewModel.switchPhase(StudyRules.PomodoroPhase.SHORT_BREAK));
        screen.findViewById(R.id.study_tab_phase_long).setOnClickListener(v ->
                viewModel.switchPhase(StudyRules.PomodoroPhase.LONG_BREAK));

        quoteView.setOnClickListener(v -> {
            quoteIndex = (quoteIndex + 1) % QUOTE_RES_IDS.length;
            quoteView.setText(QUOTE_RES_IDS[quoteIndex]);
        });

        screen.findViewById(R.id.study_open_settings).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), StudySettingsActivity.class)));

        screen.findViewById(R.id.study_manage_subjects).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), SubjectActivity.class)));

        assignmentSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressAssignmentCallback || position < 0 || position >= spinnerAssignments.size()) {
                    return;
                }
                Assignment chosen = spinnerAssignments.get(position);
                if (chosen == null) {
                    selectedAssignmentId = 0L;
                    return;
                }
                selectedAssignmentId = chosen.getId();
                selectedSubjectId = chosen.isSubjectArchived()
                        ? StudyRules.SUBJECT_GENERAL_UNSPECIFIED
                        : chosen.getSubjectId();
                selectSubjectInSpinner(selectedSubjectId);
                if (goalInput != null) {
                    goalInput.setText(chosen.getTitle());
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        subjectSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressSubjectCallback || position < 0 || position >= spinnerSubjects.size()) {
                    return;
                }
                selectedSubjectId = spinnerSubjects.get(position).getId();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        screen.findViewById(R.id.study_mode_pomodoro).setOnClickListener(v -> {
            selectedMode = StudySession.MODE_POMODORO;
            StudySessionViewModel.UiState s = viewModel == null ? null : viewModel.state().getValue();
            renderModeSelector(s == null ? StudySettings.defaults() : s.settings);
        });
        screen.findViewById(R.id.study_mode_free).setOnClickListener(v -> {
            selectedMode = StudySession.MODE_FREE;
            StudySessionViewModel.UiState s = viewModel == null ? null : viewModel.state().getValue();
            renderModeSelector(s == null ? StudySettings.defaults() : s.settings);
        });

        recentPrevButton.setOnClickListener(v -> {
            if (recentPage > 0) {
                recentPage--;
                renderRecentSessions(latestRecentSessions, latestZone);
            }
        });
        recentNextButton.setOnClickListener(v -> {
            int totalPages = (latestRecentSessions.size() + RECENT_PAGE_SIZE - 1) / RECENT_PAGE_SIZE;
            if (recentPage + 1 < totalPages) {
                recentPage++;
                renderRecentSessions(latestRecentSessions, latestZone);
            }
        });

        startButton.setOnClickListener(v -> onStartClicked());

        pauseResumeButton.setOnClickListener(v -> {
            StudySessionViewModel.UiState state = viewModel.state().getValue();
            if (state == null || state.activeSession == null) {
                return;
            }
            if (state.activeSession.isRunning()) {
                viewModel.pauseSession();
            } else {
                viewModel.resumeSession();
            }
        });

        skipBreakButton.setOnClickListener(v -> viewModel.skipBreak());

        finishButton.setOnClickListener(v -> {
            StudySessionViewModel.UiState state = viewModel.state().getValue();
            if (state == null || state.activeSession == null) {
                return;
            }
            confirmFinish(state.activeSession, state.liveFocusSeconds);
        });

        cancelButton.setOnClickListener(v -> {
            StudySessionViewModel.UiState state = viewModel.state().getValue();
            if (state == null || state.activeSession == null) {
                return;
            }
            confirmCancel(state.liveFocusSeconds);
        });

        beltStatusView.setOnClickListener(v -> {
            if (getActivity() != null) {
                BottomNavigationView nav = getActivity().findViewById(R.id.bottom_navigation);
                if (nav != null) {
                    nav.setSelectedItemId(R.id.nav_device);
                }
            }
        });
    }

    public void refreshNow() {
        if (viewModel != null) {
            viewModel.refreshData();
        }
    }

    public void prefillPomodoroDraft(long subjectId, String goalTitle) {
        startPomodoroForAssignment(0L, subjectId, goalTitle);
    }

    public void prefillPomodoroDraft(long assignmentId, long subjectId, String goalTitle) {
        startPomodoroForAssignment(assignmentId, subjectId, goalTitle);
    }

    /** Nhận bài tập từ tab Bài tập và tự động bắt đầu ngay phiên Pomodoro mới. */
    public void startPomodoroForAssignment(long assignmentId, long subjectId, String goalTitle) {
        if (viewModel != null) {
            StudySessionViewModel.UiState current = viewModel.state().getValue();
            if (current != null && current.activeSession != null) {
                if (isAdded()) {
                    Toast.makeText(
                            requireContext(),
                            R.string.assignment_pomodoro_already_running,
                            Toast.LENGTH_SHORT).show();
                }
                return;
            }
        }
        selectedMode = StudySession.MODE_POMODORO;
        selectedSubjectId = subjectId > 0 ? subjectId : StudyRules.SUBJECT_GENERAL_UNSPECIFIED;
        selectedAssignmentId = Math.max(0L, assignmentId);
        String resolvedGoal = goalTitle == null ? "" : goalTitle;
        if (goalInput != null) {
            goalInput.setText(resolvedGoal);
        }
        if (viewModel != null) {
            hasPendingAutoStart = false;
            pendingAutoStartGoal = "";
            viewModel.startSession(
                    selectedSubjectId,
                    resolvedGoal,
                    StudySession.MODE_POMODORO,
                    StudyRules.PomodoroPhase.FOCUS,
                    selectedAssignmentId);
            maybeRequestNotificationPermission(StudySession.MODE_POMODORO);
        } else {
            hasPendingAutoStart = true;
            pendingAutoStartGoal = resolvedGoal;
        }
    }

    private void onStartClicked() {
        int pos = subjectSpinner.getSelectedItemPosition();
        long subjectId = (pos < 0 || pos >= spinnerSubjects.size())
                ? StudyRules.SUBJECT_GENERAL_UNSPECIFIED
                : spinnerSubjects.get(pos).getId();

        String goal = goalInput.getText().toString();
        viewModel.startSession(
                subjectId,
                goal,
                selectedMode,
                StudyRules.PomodoroPhase.FOCUS,
                selectedAssignmentId);
        maybeRequestNotificationPermission(selectedMode);
    }

    private void maybeRequestNotificationPermission(String mode) {
        if (StudySession.MODE_POMODORO.equals(mode) && Build.VERSION.SDK_INT >= 33 && isAdded()
                && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !ReminderCoordinator.hasAskedNotificationPermission(requireContext())) {
            ReminderCoordinator.markAskedNotificationPermission(requireContext());
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void render(StudySessionViewModel.UiState state) {
        if (screen == null || state == null) {
            return;
        }

        int goalSeconds = state.settings.getDailyGoalMinutes() * 60;
        todayProgressText.setText(getString(
                R.string.study_today_progress_value,
                StudyRules.formatDurationMinutes((int) Math.min(Integer.MAX_VALUE, state.todayTotalFocusSeconds)),
                StudyRules.formatDurationMinutes(goalSeconds)));
        todayProgressBar.setProgress(StudyRules.progressPercent(
                (int) Math.min(Integer.MAX_VALUE, state.todayTotalFocusSeconds), goalSeconds));

        if (!state.notice.isEmpty()) {
            showNotice(state.notice);
        } else {
            noticeView.setVisibility(View.GONE);
        }

        if (!state.toastMessage.isEmpty()) {
            Toast.makeText(requireContext(), state.toastMessage, Toast.LENGTH_SHORT).show();
            viewModel.clearToastMessage();
        }

        if (state.phaseAlertEvent > lastHandledAlertEvent) {
            lastHandledAlertEvent = state.phaseAlertEvent;
            if (isResumed() && !PomodoroReminders.canPost(requireContext())) playPhaseCue();
        }

        if (state.assignmentSyncVersion > lastHandledAssignmentSyncVersion) {
            lastHandledAssignmentSyncVersion = state.assignmentSyncVersion;
            if (getParentFragment() instanceof StudyFragment) {
                ((StudyFragment) getParentFragment()).refreshAssignments();
            }
        }

        boolean isActive = state.activeSession != null;
        boolean stateChanged = lastActiveState != null && lastActiveState != isActive;
        lastActiveState = isActive;

        if (stateChanged && !isActive) {
            selectedAssignmentId = 0L;
            if (goalInput != null) {
                goalInput.setText("");
            }
        }

        if (!isActive) {
            setupCard.setVisibility(View.VISIBLE);
            heroCard.setVisibility(View.GONE);
            startButton.setEnabled(!state.busy);
            renderSetup(state);
        } else {
            setupCard.setVisibility(View.GONE);
            heroCard.setVisibility(View.VISIBLE);
            renderActiveHero(state);
            renderActiveControls(state);
        }

        if (stateChanged && scrollView != null) {
            scrollView.post(() -> {
                if (scrollView != null) {
                    scrollView.scrollTo(0, 0);
                }
            });
        }

        renderRecentSessions(state.recentSessions, state.zone);
    }

    private void renderActiveHero(StudySessionViewModel.UiState state) {
        StudySession session = state.activeSession;
        boolean isPomodoro = session.isPomodoro();
        phaseTabsRow.setVisibility(isPomodoro ? View.VISIBLE : View.INVISIBLE);

        int accentColor = phaseAccentColor(state.phase);
        if (session.isPaused()) {
            accentColor = COLOR_PAUSED;
        }
        renderPhaseTabs(
                state.phase,
                state.completedFocusBlocks,
                state.completedShortBreaks,
                state.completedLongBreaks,
                accentColor);

        timerClockView.setText(StudyRules.formatClock(state.displayClockSeconds));
        ringView.setAccentColor(accentColor);
        float fraction;
        if (isPomodoro) {
            int total = Math.max(1, state.phaseTotalSeconds);
            fraction = Math.max(0f, Math.min(1f, (float) state.displayClockSeconds / total));
        } else {
            int planned = Math.max(1, session.getPlannedFocusSeconds());
            fraction = Math.max(0f, Math.min(1f, (float) state.liveFocusSeconds / planned));
        }
        ringView.setProgress(fraction);

        applyDotTint(phaseDotView, accentColor);
        if (session.isPaused()) {
            phasePillText.setText(R.string.study_pill_paused);
        } else if (!isPomodoro) {
            phasePillText.setText(R.string.study_pill_free);
        } else if (state.phase == StudyRules.PomodoroPhase.SHORT_BREAK) {
            phasePillText.setText(R.string.study_pill_short_break);
        } else if (state.phase == StudyRules.PomodoroPhase.LONG_BREAK) {
            phasePillText.setText(R.string.study_pill_long_break);
        } else {
            phasePillText.setText(R.string.study_pill_focus);
        }
    }

    private void renderPhaseTabs(
            StudyRules.PomodoroPhase activePhase,
            int focusCount,
            int shortCount,
            int longCount,
            int accentColor) {
        focusTabCount.setText(String.valueOf(focusCount));
        shortTabCount.setText(String.valueOf(shortCount));
        longTabCount.setText(String.valueOf(longCount));

        stylePhaseTab(
                focusTabLabel, focusTabCount, focusTabLine,
                activePhase == StudyRules.PomodoroPhase.FOCUS, accentColor);
        stylePhaseTab(
                shortTabLabel, shortTabCount, shortTabLine,
                activePhase == StudyRules.PomodoroPhase.SHORT_BREAK, accentColor);
        stylePhaseTab(
                longTabLabel, longTabCount, longTabLine,
                activePhase == StudyRules.PomodoroPhase.LONG_BREAK, accentColor);
    }

    private static void stylePhaseTab(
            TextView label,
            TextView count,
            View line,
            boolean selected,
            int accentColor) {
        label.setTextColor(selected ? COLOR_ACTIVE_TAB_TEXT : COLOR_INACTIVE_TAB);
        count.setTextColor(selected ? accentColor : COLOR_INACTIVE_COUNT);
        line.setBackgroundColor(selected ? accentColor : Color.TRANSPARENT);
    }

    private static int phaseAccentColor(StudyRules.PomodoroPhase phase) {
        if (phase == StudyRules.PomodoroPhase.SHORT_BREAK) {
            return COLOR_SHORT_BREAK;
        }
        if (phase == StudyRules.PomodoroPhase.LONG_BREAK) {
            return COLOR_LONG_BREAK;
        }
        return COLOR_FOCUS;
    }

    private void renderSetup(StudySessionViewModel.UiState state) {
        boolean hasGeneralSubject = false;
        for (Subject s : state.activeSubjects) {
            if (StudySessionDAO.DEFAULT_GENERAL_SUBJECT_NAME
                    .equalsIgnoreCase(s.getName().trim())) {
                hasGeneralSubject = true;
                break;
            }
        }

        List<String> newKeys = new ArrayList<>();
        if (!hasGeneralSubject) {
            newKeys.add(StudyRules.SUBJECT_GENERAL_UNSPECIFIED + "|GENERAL");
        }
        for (Subject s : state.activeSubjects) {
            newKeys.add(s.getId() + "|" + s.getName() + "|"
                    + (s.getSemesterName() == null ? "" : s.getSemesterName()));
        }

        if (!newKeys.equals(renderedSubjectKeys)) {
            renderedSubjectKeys.clear();
            renderedSubjectKeys.addAll(newKeys);
            spinnerSubjects = new ArrayList<>();
            if (!hasGeneralSubject) {
                spinnerSubjects.add(new Subject(
                        StudyRules.SUBJECT_GENERAL_UNSPECIFIED,
                        getString(R.string.study_subject_general),
                        null,
                        "#6C7EE1",
                        false));
            }
            spinnerSubjects.addAll(state.activeSubjects);
            suppressSubjectCallback = true;
            subjectSpinner.setAdapter(new StudySubjectAdapter(requireContext(), spinnerSubjects));
            suppressSubjectCallback = false;
        }

        selectSubjectInSpinner(selectedSubjectId);
        renderAssignmentSpinner(state.openAssignments);

        renderModeSelector(state.settings);
    }

    private void selectSubjectInSpinner(long targetSubjectId) {
        int targetPos = 0;
        for (int i = 0; i < spinnerSubjects.size(); i++) {
            if (spinnerSubjects.get(i).getId() == targetSubjectId) {
                targetPos = i;
                break;
            }
        }
        if (!spinnerSubjects.isEmpty()) {
            selectedSubjectId = spinnerSubjects.get(targetPos).getId();
        }
        if (subjectSpinner.getSelectedItemPosition() != targetPos) {
            suppressSubjectCallback = true;
            subjectSpinner.setSelection(targetPos, false);
            suppressSubjectCallback = false;
        }
    }

    private void renderAssignmentSpinner(List<Assignment> openAssignments) {
        List<String> newKeys = new ArrayList<>();
        newKeys.add("0|NONE");
        if (openAssignments != null) {
            for (Assignment a : openAssignments) {
                newKeys.add(a.getId() + "|" + a.getTitle() + "|" + a.getSubjectName());
            }
        }
        if (!newKeys.equals(renderedAssignmentKeys)) {
            renderedAssignmentKeys.clear();
            renderedAssignmentKeys.addAll(newKeys);
            spinnerAssignments = new ArrayList<>();
            spinnerAssignments.add(null);
            List<String> labels = new ArrayList<>();
            labels.add(getString(R.string.study_assignment_none));
            if (openAssignments != null) {
                for (Assignment a : openAssignments) {
                    spinnerAssignments.add(a);
                    labels.add(a.getTitle() + " · " + a.getSubjectName());
                }
            }
            suppressAssignmentCallback = true;
            assignmentSpinner.setAdapter(new ArrayAdapter<>(
                    requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));
            suppressAssignmentCallback = false;
        }

        int targetPos = 0;
        for (int i = 1; i < spinnerAssignments.size(); i++) {
            Assignment item = spinnerAssignments.get(i);
            if (item != null && item.getId() == selectedAssignmentId) {
                targetPos = i;
                break;
            }
        }
        if (targetPos == 0) {
            selectedAssignmentId = 0L;
        }
        if (assignmentSpinner.getSelectedItemPosition() != targetPos) {
            suppressAssignmentCallback = true;
            assignmentSpinner.setSelection(targetPos, false);
            suppressAssignmentCallback = false;
        }
    }

    private void renderModeSelector(StudySettings settings) {
        boolean isPomodoro = StudySession.MODE_POMODORO.equals(selectedMode);
        TextView pomoTab = screen.findViewById(R.id.study_mode_pomodoro);
        TextView freeTab = screen.findViewById(R.id.study_mode_free);

        pomoTab.setSelected(isPomodoro);
        pomoTab.setTextColor(ContextCompat.getColor(
                requireContext(), isPomodoro ? R.color.white : R.color.header_icon));
        freeTab.setSelected(!isPomodoro);
        freeTab.setTextColor(ContextCompat.getColor(
                requireContext(), !isPomodoro ? R.color.white : R.color.header_icon));

        if (isPomodoro) {
            modeSummaryView.setText(getString(
                    R.string.study_pomodoro_summary,
                    settings.getFocusMinutes(),
                    settings.getShortBreakMinutes(),
                    settings.getLongBreakMinutes(),
                    settings.getCyclesBeforeLongBreak()));
        } else {
            modeSummaryView.setText(R.string.study_free_summary);
        }
    }

    private void renderActiveControls(StudySessionViewModel.UiState state) {
        StudySession session = state.activeSession;
        applySubjectDotColor(session.getSubjectColorHex());
        activeSubjectView.setText(session.getSubjectName());

        String goal = session.getGoal();
        if (goal == null || goal.isEmpty()) {
            activeGoalView.setVisibility(View.GONE);
        } else {
            activeGoalView.setVisibility(View.VISIBLE);
            activeGoalView.setText(goal);
        }

        activeFocusSummaryView.setText(getString(
                R.string.study_focus_accumulated,
                StudyRules.formatDurationMinutes(state.liveFocusSeconds)));

        pauseResumeButton.setText(session.isRunning()
                ? R.string.study_btn_pause
                : R.string.study_btn_resume);

        boolean inBreak = session.isPomodoro() && state.phase != StudyRules.PomodoroPhase.FOCUS;
        skipBreakButton.setVisibility(inBreak ? View.VISIBLE : View.GONE);

        pauseResumeButton.setEnabled(!state.busy);
        finishButton.setEnabled(!state.busy);
        skipBreakButton.setEnabled(!state.busy);
        cancelButton.setEnabled(!state.busy);
    }

    private void renderRecentSessions(List<StudySession> sessions, ZoneId zone) {
        latestRecentSessions = sessions == null ? new ArrayList<>() : sessions;
        if (zone != null) {
            latestZone = zone;
        }
        recentListView.removeAllViews();
        if (latestRecentSessions.isEmpty()) {
            recentEmptyView.setVisibility(View.VISIBLE);
            recentPagerView.setVisibility(View.GONE);
            return;
        }
        recentEmptyView.setVisibility(View.GONE);

        int total = latestRecentSessions.size();
        int totalPages = (total + RECENT_PAGE_SIZE - 1) / RECENT_PAGE_SIZE;
        recentPage = Math.max(0, Math.min(recentPage, totalPages - 1));
        int start = recentPage * RECENT_PAGE_SIZE;
        int end = Math.min(total, start + RECENT_PAGE_SIZE);

        for (int i = start; i < end; i++) {
            StudySession item = latestRecentSessions.get(i);
            if (i > start) {
                View divider = new View(requireContext());
                divider.setBackgroundColor(ContextCompat.getColor(
                        requireContext(), R.color.header_avatar_background));
                recentListView.addView(divider, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.max(1, Math.round(getResources().getDisplayMetrics().density))));
            }
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.VERTICAL);
            int padV = Math.round(8 * getResources().getDisplayMetrics().density);
            row.setPadding(0, padV, 0, padV);

            TextView title = new TextView(requireContext());
            title.setTextColor(ContextCompat.getColor(requireContext(), R.color.header_title));
            title.setTextSize(14f);
            title.setText(item.getSubjectName()
                    + (item.getGoal() == null ? "" : " — " + item.getGoal()));

            long timestamp = item.getEndedAtMs() != null
                    ? item.getEndedAtMs()
                    : (item.getStartedAtMs() != null ? item.getStartedAtMs() : item.getUpdatedAtMs());
            String when = Instant.ofEpochMilli(timestamp).atZone(latestZone).format(RECENT_TIME_FORMAT);
            String statusLabel = statusText(item.getStatus());

            TextView meta = new TextView(requireContext());
            meta.setTextColor(ContextCompat.getColor(requireContext(), R.color.header_subtitle));
            meta.setTextSize(12f);
            meta.setText(getString(
                    R.string.study_recent_item_meta,
                    when,
                    StudyRules.formatDurationMinutes(item.getFocusSeconds()),
                    statusLabel));

            row.addView(title);
            row.addView(meta);
            recentListView.addView(row);
        }

        if (totalPages > 1) {
            recentPagerView.setVisibility(View.VISIBLE);
            recentPageInfoView.setText(getString(R.string.study_page_indicator, recentPage + 1, totalPages));
            boolean canPrev = recentPage > 0;
            boolean canNext = recentPage + 1 < totalPages;
            recentPrevButton.setEnabled(canPrev);
            recentPrevButton.setAlpha(canPrev ? 1f : 0.45f);
            recentNextButton.setEnabled(canNext);
            recentNextButton.setAlpha(canNext ? 1f : 0.45f);
        } else {
            recentPagerView.setVisibility(View.GONE);
        }
    }

    private String statusText(String status) {
        if (StudySession.STATUS_COMPLETED.equals(status)) {
            return getString(R.string.study_status_completed);
        }
        if (StudySession.STATUS_INTERRUPTED.equals(status)) {
            return getString(R.string.study_status_interrupted);
        }
        return getString(R.string.study_status_cancelled);
    }

    private void confirmFinish(StudySession session, int liveFocusSeconds) {
        dismissDialog();
        activeDialog = new AlertDialog.Builder(
                new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject))
                .setTitle(R.string.study_finish_dialog_title)
                .setMessage(getString(
                        R.string.study_finish_dialog_message,
                        session.getSubjectName(),
                        StudyRules.formatDurationMinutes(liveFocusSeconds)))
                .setNegativeButton(R.string.study_dialog_close, null)
                .setPositiveButton(R.string.study_finish_dialog_confirm, (dialog, which) ->
                        viewModel.finishSession(
                                StudySession.STATUS_COMPLETED,
                                getString(R.string.study_session_saved_completed)))
                .show();
    }

    private void confirmCancel(int liveFocusSeconds) {
        dismissDialog();
        activeDialog = new AlertDialog.Builder(
                new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject))
                .setTitle(R.string.study_cancel_dialog_title)
                .setMessage(getString(
                        R.string.study_cancel_dialog_message,
                        StudyRules.formatDurationMinutes(liveFocusSeconds)))
                .setNegativeButton(R.string.study_dialog_close, null)
                .setPositiveButton(R.string.study_cancel_dialog_confirm, (dialog, which) ->
                        viewModel.finishSession(
                                StudySession.STATUS_CANCELLED,
                                getString(R.string.study_session_saved_cancelled)))
                .show();
    }

    private void renderBeltStatus(@Nullable SmartStudyBleClient.State bleState) {
        if (beltStatusView == null || !isAdded()) {
            return;
        }
        int textRes;
        int colorRes;
        if (bleState == null) {
            textRes = R.string.study_belt_placeholder;
            colorRes = R.color.header_icon;
        } else if (bleState.phase == SmartStudyBleClient.Phase.READY) {
            if (bleState.sensorError) {
                textRes = R.string.study_belt_sensor_error;
                colorRes = R.color.header_notification_dot;
            } else if (bleState.evaluation != null && bleState.evaluation.badPosture) {
                textRes = R.string.study_belt_connected_bad;
                colorRes = R.color.header_notification_dot;
            } else if (bleState.evaluation != null && bleState.evaluation.assessing()) {
                textRes = R.string.study_belt_connected_good;
                colorRes = R.color.PeriwinkleBlue;
            } else {
                textRes = R.string.study_belt_connected_idle;
                colorRes = R.color.PeriwinkleBlue;
            }
        } else if (bleState.active()) {
            textRes = R.string.study_belt_connecting;
            colorRes = R.color.PeriwinkleBlue;
        } else {
            textRes = R.string.study_belt_placeholder;
            colorRes = R.color.header_icon;
        }
        beltStatusView.setText(textRes);
        beltStatusView.setTextColor(ContextCompat.getColor(requireContext(), colorRes));
    }

    private void applySubjectDotColor(String colorHex) {
        int color;
        try {
            color = Color.parseColor(colorHex);
        } catch (IllegalArgumentException invalid) {
            color = Color.parseColor("#6C7EE1");
        }
        applyDotTint(activeSubjectDot, color);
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

    private void playPhaseCue() {
        if (screen != null) {
            screen.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
        try {
            Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (sound != null) {
                Ringtone ringtone = RingtoneManager.getRingtone(requireContext(), sound);
                if (ringtone != null) {
                    ringtone.play();
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void showNotice(String text) {
        noticeView.setText(text);
        noticeView.setVisibility(View.VISIBLE);
    }

    private void dismissDialog() {
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString(STATE_MODE, selectedMode);
        outState.putLong(STATE_SUBJECT_ID, selectedSubjectId);
        if (goalInput != null) {
            outState.putString(STATE_GOAL_TEXT, goalInput.getText().toString());
        }
        outState.putInt(STATE_LAST_ALERT, lastHandledAlertEvent);
        outState.putInt(STATE_QUOTE_INDEX, quoteIndex);
        outState.putInt(STATE_RECENT_PAGE, recentPage);
        outState.putLong(STATE_SELECTED_ASSIGNMENT_ID, selectedAssignmentId);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onPause() {
        dismissDialog();
        if (viewModel != null) {
            viewModel.checkpointIfRunning();
        }
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        dismissDialog();
        renderedSubjectKeys.clear();
        renderedAssignmentKeys.clear();
        beltStatusView = null;
        scrollView = null;
        screen = null;
        super.onDestroyView();
    }
}
