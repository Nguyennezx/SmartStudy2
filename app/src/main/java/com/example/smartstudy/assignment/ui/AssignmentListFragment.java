package com.example.smartstudy.assignment.ui;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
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
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.ui.SubjectActivity;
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
    private Spinner subjectSpinner;
    private TextView summaryView;
    private View statusContainer;
    private TextView statusText;
    private MaterialButton emptyAction;
    private AlertDialog activeDialog;

    private boolean suppressSpinnerCallback;
    private List<Subject> spinnerSubjects = new ArrayList<>();
    private final List<Long> renderedSubjectIds = new ArrayList<>();

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> AssignmentReminderCoordinator.refresh(requireContext()));

    public static AssignmentListFragment newInstance() {
        return new AssignmentListFragment();
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        screen = inflater.inflate(R.layout.fragment_assignment_list, container, false);
        subjectSpinner = screen.findViewById(R.id.assignment_subject_filter);
        summaryView = screen.findViewById(R.id.assignment_summary);
        statusContainer = screen.findViewById(R.id.assignment_status_container);
        statusText = screen.findViewById(R.id.assignment_status_text);
        emptyAction = screen.findViewById(R.id.assignment_empty_action);

        adapter = new AssignmentAdapter(new AssignmentAdapter.Listener() {
            @Override
            public void onToggleDone(Assignment assignment) {
                viewModel.toggleDone(assignment);
            }

            @Override
            public void onMoreClicked(Assignment assignment) {
                showQuickActions(assignment);
            }
        });

        ListView listView = screen.findViewById(R.id.assignment_list);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> openEditor(id));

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
        if (viewModel != null) {
            viewModel.reload();
        }
    }

    private void render(AssignmentListViewModel.UiState state) {
        if (screen == null || state == null) {
            return;
        }
        renderSubjectSpinner(state.activeSubjects, state.subjectIdFilter);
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
            if (state.activeSubjects.isEmpty() && state.allAssignments.isEmpty()) {
                statusText.setText(R.string.assignment_empty_no_subjects);
                emptyAction.setText(R.string.assignment_manage_subjects);
                emptyAction.setOnClickListener(v -> startActivity(new Intent(requireContext(), SubjectActivity.class)));
                emptyAction.setVisibility(View.VISIBLE);
            } else if (state.allAssignments.isEmpty()) {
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
        List<Long> newIds = new ArrayList<>();
        newIds.add(0L);
        for (Subject s : activeSubjects) {
            newIds.add(s.getId());
        }

        if (!newIds.equals(renderedSubjectIds)) {
            renderedSubjectIds.clear();
            renderedSubjectIds.addAll(newIds);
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

    private void openEditor(long assignmentId) {
        Intent intent = new Intent(requireContext(), AssignmentEditActivity.class);
        if (assignmentId > 0) {
            intent.putExtra(AssignmentEditActivity.EXTRA_ASSIGNMENT_ID, assignmentId);
        }
        startActivity(intent);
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
        screen = null;
        super.onDestroyView();
    }
}
