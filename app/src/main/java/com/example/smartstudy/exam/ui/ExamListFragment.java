package com.example.smartstudy.exam.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.ExamRules;
import com.example.smartstudy.subject.data.Semester;
import java.util.List;

public final class ExamListFragment extends Fragment {
    public static final String REQUEST_FILTER = "exam_show_filter";
    public static final String FILTER_STATUS = "filter";
    private static final String FILTER_SEMESTER = "semester_id";
    private View screen;
    private ExamViewModel model;
    private ExamAdapter adapter;
    private int filter = ExamRules.UPCOMING;
    private long semesterId;
    private AlertDialog semesterDialog;

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            if (screen != null && isResumed()) {
                model.reload();
                screen.postDelayed(this, 60000);
            }
        }
    };
    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup container, @Nullable Bundle state) {
        screen = inflater.inflate(R.layout.fragment_exams, container, false);
        if (state != null) {
            filter = state.getInt(FILTER_STATUS, ExamRules.UPCOMING);
            semesterId = state.getLong(FILTER_SEMESTER);
        }
        adapter = new ExamAdapter();
        ListView list = screen.findViewById(R.id.exam_list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> startActivity(
                new Intent(requireContext(), ExamDetailActivity.class).putExtra(ExamDetailActivity.EXTRA_ID, id)));
        screen.findViewById(R.id.exam_filter_0).setOnClickListener(v -> selectFilter(ExamRules.UPCOMING));
        screen.findViewById(R.id.exam_filter_1).setOnClickListener(v -> selectFilter(ExamRules.PAST));
        screen.findViewById(R.id.exam_filter_semester).setOnClickListener(v -> chooseSemester());
        screen.findViewById(R.id.exam_list_add).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ExamEditActivity.class)));
        return screen;
    }
    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        model = new ViewModelProvider(this).get(ExamViewModel.class);
        model.state().observe(getViewLifecycleOwner(), result -> render());
        getParentFragmentManager().setFragmentResultListener(REQUEST_FILTER, getViewLifecycleOwner(),
                (key, request) -> {
                    int requested = request.getInt(FILTER_STATUS, ExamRules.UPCOMING);
                    if (requested == ExamRules.UPCOMING) semesterId = 0;
                    selectFilter(requested);
                });
        screen.findViewById(R.id.exam_list_status).setOnClickListener(v -> model.reload());
    }
    @Override public void onResume() {
        super.onResume();
        model.reload();
        screen.removeCallbacks(minute);
        screen.postDelayed(minute, 60000);
    }
    @Override public void onPause() {
        if (screen != null) screen.removeCallbacks(minute);
        if (semesterDialog != null) semesterDialog.dismiss();
        super.onPause();
    }

    private void selectFilter(int selected) {
        filter = selected;
        renderFromTop();
    }

    private void chooseSemester() {
        List<Semester> semesters = model.state().getValue().semesters;
        String[] labels = new String[semesters.size() + 1];
        labels[0] = getString(R.string.semester_all);
        int selected = 0;
        for (int index = 0; index < semesters.size(); index++) {
            Semester semester = semesters.get(index);
            labels[index + 1] = semester.toString();
            if (semester.getId() == semesterId) selected = index + 1;
        }
        semesterDialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.exam_semester_filter)
                .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                    semesterId = index == 0 ? 0 : semesters.get(index - 1).getId();
                    dialog.dismiss();
                    renderFromTop();
                })
                .setNegativeButton(R.string.subject_cancel, null)
                .show();
        semesterDialog.setOnDismissListener(dialog -> semesterDialog = null);
    }

    private void renderFromTop() {
        render();
        if (!adapter.isEmpty()) {
            ((ListView) screen.findViewById(R.id.exam_list)).setSelection(0);
        }
    }

    private void render() {
        if (screen == null || model == null) return;
        ExamViewModel.State state = model.state().getValue();
        String semesterName = null;
        for (Semester semester : state.semesters) {
            if (semester.getId() == semesterId) {
                semesterName = semester.getName();
                break;
            }
        }
        if (state.loaded && semesterName == null) semesterId = 0;
        TextView semesterButton = screen.findViewById(R.id.exam_filter_semester);
        semesterButton.setText(semesterName == null ? getString(R.string.exam_semester_filter)
                : getString(R.string.exam_semester_filter_selected, semesterName));
        semesterButton.setEnabled(state.loaded);
        long now = System.currentTimeMillis();
        Long selected = semesterId == 0 ? null : semesterId;
        adapter.setItems(ExamRules.filter(state.exams, filter, now, selected), state.zone, filter, now);

        TextView message = screen.findViewById(R.id.exam_list_status);
        boolean loading = !state.loaded && state.error.isEmpty();
        if (!state.error.isEmpty()) message.setText(state.error);
        else if (loading) message.setText(R.string.exam_loading);
        else if (adapter.isEmpty()) message.setText(filter == ExamRules.UPCOMING ? R.string.exam_none_upcoming
                : filter == ExamRules.PAST ? R.string.exam_empty_past : R.string.exam_empty_cancelled);
        message.setVisibility(loading || !state.error.isEmpty() || adapter.isEmpty() ? View.VISIBLE : View.GONE);
        screen.findViewById(R.id.exam_filter_0).setSelected(filter == ExamRules.UPCOMING);
        screen.findViewById(R.id.exam_filter_1).setSelected(filter == ExamRules.PAST);
        screen.findViewById(R.id.exam_filter_2).setVisibility(filter == ExamRules.CANCELLED ? View.VISIBLE : View.GONE);
        screen.findViewById(R.id.exam_filter_2).setSelected(filter == ExamRules.CANCELLED);
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        out.putInt(FILTER_STATUS, filter);
        out.putLong(FILTER_SEMESTER, semesterId);
        super.onSaveInstanceState(out);
    }
    @Override public void onDestroyView() {
        screen.removeCallbacks(minute);
        screen = null;
        super.onDestroyView();
    }
}
