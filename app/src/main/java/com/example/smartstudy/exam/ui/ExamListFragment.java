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
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.ExamRules;

public final class ExamListFragment extends Fragment {
    public static final String REQUEST_UPCOMING = "exam_show_upcoming";
    private View screen;
    private ExamViewModel model;
    private ExamAdapter adapter;
    private int filter;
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
        filter = state == null ? ExamRules.UPCOMING : state.getInt("filter", ExamRules.UPCOMING);
        adapter = new ExamAdapter();
        ListView list = screen.findViewById(R.id.exam_list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> startActivity(
                new Intent(requireContext(), ExamDetailActivity.class).putExtra(ExamDetailActivity.EXTRA_ID, id)));
        int[] ids = {R.id.exam_filter_0, R.id.exam_filter_1, R.id.exam_filter_2};
        for (int index = 0; index < ids.length; index++) {
            int selected = index;
            screen.findViewById(ids[index]).setOnClickListener(v -> { filter = selected; render(); });
        }
        return screen;
    }
    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        model = new ViewModelProvider(this).get(ExamViewModel.class);
        model.state().observe(getViewLifecycleOwner(), result -> render());
        getParentFragmentManager().setFragmentResultListener(REQUEST_UPCOMING, getViewLifecycleOwner(),
                (key, request) -> {
                    filter = ExamRules.UPCOMING;
                    render();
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
        super.onPause();
    }
    private void render() {
        if (screen == null || model == null) return;
        ExamViewModel.State state = model.state().getValue();
        adapter.setItems(ExamRules.filter(state.exams, filter, System.currentTimeMillis()), state.zone);
        TextView message = screen.findViewById(R.id.exam_list_status);
        if (!state.error.isEmpty()) message.setText(state.error);
        else if (state.busy) message.setText(R.string.exam_loading);
        else if (adapter.isEmpty()) message.setText(filter == ExamRules.UPCOMING ? R.string.exam_none_upcoming
                : filter == ExamRules.PAST ? R.string.exam_empty_past : R.string.exam_empty_cancelled);
        message.setVisibility(state.busy || !state.error.isEmpty() || adapter.isEmpty() ? View.VISIBLE : View.GONE);
        int[] ids = {R.id.exam_filter_0, R.id.exam_filter_1, R.id.exam_filter_2};
        for (int index = 0; index < ids.length; index++) {
            TextView button = screen.findViewById(ids[index]);
            button.setSelected(index == filter);
            button.setTextColor(ContextCompat.getColor(requireContext(), index == filter
                    ? R.color.white : R.color.header_icon));
        }
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        out.putInt("filter", filter);
        super.onSaveInstanceState(out);
    }
    @Override public void onDestroyView() {
        screen.removeCallbacks(minute);
        screen = null;
        super.onDestroyView();
    }
}
