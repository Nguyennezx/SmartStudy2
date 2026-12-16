package com.example.smartstudy.assignment.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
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
import com.example.smartstudy.assignment.data.AssignmentRules;
import com.example.smartstudy.assignment.reminder.AssignmentReminderCoordinator;
import com.example.smartstudy.study.StudyFragment;
import com.example.smartstudy.study.data.StudyRules;
import com.example.smartstudy.subject.data.Subject;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/** Màn hình danh sách, lọc và thao tác nhanh bài tập trong tab Học tập. */
public final class AssignmentListFragment extends Fragment {
    private static final String PREFS_NAME = "assignment_ui_prefs";
    private static final String KEY_ASKED_NOTIFICATION = "asked_notification_permission";

    private View screen;
    private AssignmentListViewModel viewModel;
    private AssignmentAdapter adapter;
    private EditText searchInput;
    private View searchClear;
    private Spinner subjectSpinner;
    private Spinner sortSpinner;
    private TextView summaryView;
    private View statusContainer;
    private TextView statusText;
    private MaterialButton emptyAction;
    private AlertDialog activeDialog;

    private boolean suppressSpinnerCallback;
    private boolean suppressSortCallback;
    private boolean suppressSearchCallback;
    private List<Subject> spinnerSubjects = new ArrayList<>();
    private final List<String> renderedSubjectKeys = new ArrayList<>();

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> AssignmentReminderCoordinator.refresh(requireContext()));

    private final ActivityResultLauncher<Intent> editorLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                            return;
                        }
                        Intent data = result.getData();
                        if (data.getBooleanExtra(AssignmentEditActivity.RESULT_START_POMODORO, false)) {
                            long aid = data.getLongExtra(AssignmentEditActivity.RESULT_ASSIGNMENT_ID, 0L);
                            long sid = data.getLongExtra(AssignmentEditActivity.RESULT_SUBJECT_ID, 0L);
                            String goal = data.getStringExtra(AssignmentEditActivity.RESULT_GOAL_TITLE);
                            if (getParentFragment() instanceof StudyFragment) {
                                ((StudyFragment) getParentFragment())
                                        .openPomodoroForAssignment(aid, sid, goal);
                            }
                        }
                    });

    public static AssignmentListFragment newInstance() {
        return new AssignmentListFragment();
    }

    public void refreshNow() {
        if (viewModel != null) {
            viewModel.reload();
        }
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        screen = inflater.inflate(R.layout.fragment_assignment_list, container, false);
        searchInput = screen.findViewById(R.id.assignment_search_input);
        searchClear = screen.findViewById(R.id.assignment_search_clear);
        subjectSpinner = screen.findViewById(R.id.assignment_subject_filter);
        sortSpinner = screen.findViewById(R.id.assignment_sort_spinner);
        summaryView = screen.findViewById(R.id.assignment_summary);
        statusContainer = screen.findViewById(R.id.assignment_status_container);
        statusText = screen.findViewById(R.id.assignment_status_text);
        emptyAction = screen.findViewById(R.id.assignment_empty_action);

        adapter = new AssignmentAdapter(new AssignmentAdapter.Listener() {
            @Override
            public void onSetDone(Assignment assignment, boolean done) {
                viewModel.setDone(assignment.getId(), done);
            }

            @Override
            public void onCycleStatus(Assignment assignment) {
                String next = AssignmentRules.nextStatus(assignment.getStatus());
                viewModel.updateStatus(assignment.getId(), next, () -> {
                    if (isAdded()) {
                        Toast.makeText(
                                requireContext(),
                                getString(R.string.assignment_status_changed, statusLabel(next)),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onStartStudy(Assignment assignment) {
                startPomodoroForAssignment(assignment);
            }

            @Override
            public void onMoreClicked(Assignment assignment) {
                showQuickActions(assignment);
            }
        });

        ListView listView = screen.findViewById(R.id.assignment_list);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> openEditor(id));
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            Assignment item = adapter.getItem(position);
            if (item != null) {
                showQuickActions(item);
                return true;
            }
            return false;
        });

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String text = s == null ? "" : s.toString();
                searchClear.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
                if (!suppressSearchCallback && viewModel != null) {
                    viewModel.setSearchQuery(text);
                }
            }
        });
        searchClear.setOnClickListener(v -> searchInput.setText(""));

        ArrayAdapter<String> sortAdapter = new ArrayAdapter<>(
                requireContext(),
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{
                        getString(R.string.assignment_sort_due),
                        getString(R.string.assignment_sort_priority),
                        getString(R.string.assignment_sort_newest)
                });
        sortSpinner.setAdapter(sortAdapter);
        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressSortCallback || viewModel == null) {
                    return;
                }
                viewModel.setSortMode(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        subjectSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressSpinnerCallback || position < 0 || position >= spinnerSubjects.size()) {
                    return;
                }
                viewModel.setSubjectIdFilter(spinnerSubjects.get(position).getId());
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        int[] filterIds = filterTabIds();
        for (int mode = 0; mode < filterIds.length; mode++) {
            int selectedMode = mode;
            screen.findViewById(filterIds[mode]).setOnClickListener(v -> viewModel.setFilterMode(selectedMode));
        }

        statusText.setOnClickListener(v -> {
            AssignmentListViewModel.UiState current = viewModel.state().getValue();
            if (current != null && !current.error.isEmpty()) {
                viewModel.reload();
            }
        });

        return screen;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(AssignmentListViewModel.class);
        viewModel.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override
    public void onResume() {
        super.onResume();
        AssignmentReminderCoordinator.refresh(requireContext());
        if (viewModel != null) {
            viewModel.reload();
        }
    }

    private void render(AssignmentListViewModel.UiState state) {
        if (screen == null || state == null) {
            return;
        }
        renderSubjectSpinner(state.activeSubjects, state.subjectIdFilter);
        renderSortAndSearch(state.sortMode, state.searchQuery);
        renderFilterTabs(state.filterMode);

        summaryView.setText(getString(
                R.string.assignment_summary_counts,
                state.openCount,
                state.overdueCount,
                state.doneCount));

        adapter.setItems(state.visibleAssignments, state.zone);

        if (!state.error.isEmpty()) {
            statusContainer.setVisibility(View.VISIBLE);
            statusText.setText(state.error);
            emptyAction.setVisibility(View.GONE);
        } else if (state.loading && state.allAssignments.isEmpty()) {
            statusContainer.setVisibility(View.VISIBLE);
            statusText.setText(R.string.assignment_loading);
            emptyAction.setVisibility(View.GONE);
        } else if (state.visibleAssignments.isEmpty()) {
            statusContainer.setVisibility(View.VISIBLE);
            if (state.allAssignments.isEmpty()) {
                statusText.setText(R.string.assignment_empty_all);
                emptyAction.setText(R.string.study_add_assignment);
                emptyAction.setOnClickListener(v -> openEditor(0L));
                emptyAction.setVisibility(View.VISIBLE);
            } else {
                statusText.setText(R.string.assignment_empty_filtered);
                emptyAction.setVisibility(View.GONE);
            }
        } else {
            statusContainer.setVisibility(View.GONE);
        }

        maybeRequestNotificationPermission(state.allAssignments);
    }

    private void renderSubjectSpinner(List<Subject> activeSubjects, long selectedSubjectId) {
        List<String> newKeys = new ArrayList<>();
        newKeys.add("0|ALL");
        for (Subject s : activeSubjects) {
            newKeys.add(s.getId() + "|" + s.getName() + "|"
                    + (s.getSemesterName() == null ? "" : s.getSemesterName()));
        }

        if (!newKeys.equals(renderedSubjectKeys)) {
            renderedSubjectKeys.clear();
            renderedSubjectKeys.addAll(newKeys);
            spinnerSubjects = new ArrayList<>();
            spinnerSubjects.add(new Subject(0L, getString(R.string.assignment_all_subjects), null, "#6C7EE1", false));
            spinnerSubjects.addAll(activeSubjects);

            suppressSpinnerCallback = true;
            subjectSpinner.setAdapter(new AssignmentSubjectAdapter(requireContext(), spinnerSubjects));
            suppressSpinnerCallback = false;
        }

        int targetPosition = 0;
        for (int i = 0; i < spinnerSubjects.size(); i++) {
            if (spinnerSubjects.get(i).getId() == selectedSubjectId) {
                targetPosition = i;
                break;
            }
        }
        if (subjectSpinner.getSelectedItemPosition() != targetPosition) {
            suppressSpinnerCallback = true;
            subjectSpinner.setSelection(targetPosition, false);
            suppressSpinnerCallback = false;
        }
    }

    private void renderSortAndSearch(int sortMode, String searchQuery) {
        int clampedSort = Math.max(0, Math.min(sortMode, 2));
        if (sortSpinner.getSelectedItemPosition() != clampedSort) {
            suppressSortCallback = true;
            sortSpinner.setSelection(clampedSort, false);
            suppressSortCallback = false;
        }
        String currentText = searchInput.getText().toString();
        String desiredText = searchQuery == null ? "" : searchQuery;
        if (!currentText.equals(desiredText)) {
            suppressSearchCallback = true;
            searchInput.setText(desiredText);
            searchInput.setSelection(desiredText.length());
            suppressSearchCallback = false;
        }
        searchClear.setVisibility(desiredText.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void renderFilterTabs(int activeMode) {
        int[] filterIds = filterTabIds();
        for (int i = 0; i < filterIds.length; i++) {
            TextView tab = screen.findViewById(filterIds[i]);
            boolean selected = (i == activeMode);
            tab.setSelected(selected);
            tab.setTextColor(ContextCompat.getColor(
                    requireContext(),
                    selected ? R.color.white : R.color.header_icon));
        }
    }

    private void showQuickActions(Assignment assignment) {
        dismissDialog();
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (!assignment.isDone()) {
            labels.add(getString(R.string.assignment_action_start_pomodoro));
            actions.add(() -> startPomodoroForAssignment(assignment));
        }
        if (!Assignment.STATUS_TODO.equals(assignment.getStatus())) {
            labels.add(getString(R.string.assignment_action_mark_todo));
            actions.add(() -> viewModel.updateStatus(assignment.getId(), Assignment.STATUS_TODO));
        }
        if (!Assignment.STATUS_IN_PROGRESS.equals(assignment.getStatus())) {
            labels.add(getString(R.string.assignment_action_mark_in_progress));
            actions.add(() -> viewModel.updateStatus(assignment.getId(), Assignment.STATUS_IN_PROGRESS));
        }
        if (!Assignment.STATUS_DONE.equals(assignment.getStatus())) {
            labels.add(getString(R.string.assignment_action_mark_done));
            actions.add(() -> viewModel.updateStatus(assignment.getId(), Assignment.STATUS_DONE));
        }
        labels.add(getString(R.string.assignment_action_edit));
        actions.add(() -> openEditor(assignment.getId()));
        labels.add(getString(R.string.assignment_action_delete));
        actions.add(() -> confirmDelete(assignment));

        activeDialog = new AlertDialog.Builder(
                new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject))
                .setTitle(assignment.getTitle())
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(R.string.assignment_cancel, null)
                .show();
    }

    private void confirmDelete(Assignment assignment) {
        dismissDialog();
        activeDialog = new AlertDialog.Builder(
                new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject))
                .setTitle(R.string.assignment_delete_title)
                .setMessage(getString(R.string.assignment_delete_message, assignment.getTitle()))
                .setNegativeButton(R.string.assignment_cancel, null)
                .setPositiveButton(R.string.assignment_delete_confirm, (dialog, which) ->
                        viewModel.delete(assignment.getId(), () -> {
                            if (isAdded()) {
                                Toast.makeText(requireContext(), R.string.assignment_deleted, Toast.LENGTH_SHORT).show();
                            }
                        }))
                .show();
    }

    private void startPomodoroForAssignment(Assignment assignment) {
        if (getParentFragment() instanceof StudyFragment) {
            long targetSubjectId = assignment.isSubjectArchived()
                    ? StudyRules.SUBJECT_GENERAL_UNSPECIFIED
                    : assignment.getSubjectId();
            ((StudyFragment) getParentFragment())
                    .openPomodoroForAssignment(
                            assignment.getId(), targetSubjectId, assignment.getTitle());
        }
    }

    private void openEditor(long assignmentId) {
        Intent intent = new Intent(requireContext(), AssignmentEditActivity.class);
        intent.putExtra(AssignmentEditActivity.EXTRA_FROM_STUDY_LIST, true);
        if (assignmentId > 0) {
            intent.putExtra(AssignmentEditActivity.EXTRA_ASSIGNMENT_ID, assignmentId);
        }
        editorLauncher.launch(intent);
    }

    private void maybeRequestNotificationPermission(List<Assignment> assignments) {
        if (Build.VERSION.SDK_INT < 33 || !isResumed()) {
            return;
        }
        boolean hasReminder = false;
        for (Assignment a : assignments) {
            if (!a.isDone() && a.getDueAtMs() != null && a.getRemindBeforeMinutes() != null) {
                hasReminder = true;
                break;
            }
        }
        if (!hasReminder) {
            return;
        }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_ASKED_NOTIFICATION, false)) {
            return;
        }
        prefs.edit().putBoolean(KEY_ASKED_NOTIFICATION, true).apply();
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
    }

    private String statusLabel(String status) {
        if (Assignment.STATUS_DONE.equals(status)) {
            return getString(R.string.assignment_status_done);
        }
        if (Assignment.STATUS_IN_PROGRESS.equals(status)) {
            return getString(R.string.assignment_status_in_progress);
        }
        return getString(R.string.assignment_status_todo);
    }

    private static int[] filterTabIds() {
        return new int[]{
                R.id.assignment_filter_all,
                R.id.assignment_filter_todo,
                R.id.assignment_filter_in_progress,
                R.id.assignment_filter_done,
                R.id.assignment_filter_upcoming,
                R.id.assignment_filter_overdue
        };
    }

    private void dismissDialog() {
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
    }

    @Override
    public void onPause() {
        dismissDialog();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        dismissDialog();
        renderedSubjectKeys.clear();
        screen = null;
        super.onDestroyView();
    }
}
