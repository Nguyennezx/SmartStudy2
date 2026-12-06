package com.example.smartstudy.home;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.ui.ExamDetailActivity;
import com.example.smartstudy.home.data.HomeSnapshot;
import com.example.smartstudy.home.data.TodayAgenda;
import com.example.smartstudy.schedule.ScheduleFragment;
import com.example.smartstudy.schedule.data.Schedule;
import com.example.smartstudy.schedule.data.ScheduleOccurrence;
import com.example.smartstudy.schedule.data.ScheduleRules;
import com.example.smartstudy.schedule.reminder.ReminderCoordinator;
import com.example.smartstudy.schedule.ui.ScheduleDialogs;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** C3/C4: Fragment, layout XML, sự kiện và ListView. HomeDAO đọc SQLite theo C6. */
public class HomeFragment extends Fragment {
    public static final String REQUEST_SCHEDULES_CHANGED = "home_schedules_changed";
    private static final Locale VIETNAMESE = new Locale("vi", "VN");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d 'tháng' M", VIETNAMESE);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter SHORT_DATE_TIME = DateTimeFormatter.ofPattern("dd/MM · HH:mm");

    private View screen, header, featured;
    private ListView list;
    private TextView footer;
    private HomeAgendaAdapter adapter;
    private HomeViewModel model;
    private HomeSnapshot snapshot;
    private AlertDialog activeDialog;
    private ScheduleDialogs scheduleDialogs;
    private int tab = R.id.home_tab_lessons;
    private final Runnable minuteRefresh = new Runnable() {
        @Override public void run() {
            if (screen != null && isResumed()) {
                model.reload();
                screen.postDelayed(this, 60000);
            }
        }
    };

    public static HomeFragment newInstance() { return new HomeFragment(); }

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup container, @Nullable Bundle state) {
        screen = inflater.inflate(R.layout.fragment_home, container, false);
        return screen;
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        model = new ViewModelProvider(this).get(HomeViewModel.class);
        scheduleDialogs = new ScheduleDialogs(requireContext(), this::startActivity, this::deleteSchedule);
        getParentFragmentManager().setFragmentResultListener(REQUEST_SCHEDULES_CHANGED,
                getViewLifecycleOwner(), (key, result) -> model.reload());
        tab = model.selectedTab();
        list = view.findViewById(R.id.home_list);
        header = getLayoutInflater().inflate(R.layout.view_home_list_header, list, false);
        featured = header.findViewById(R.id.home_featured);
        featured.setClipToOutline(true);
        footer = (TextView) getLayoutInflater().inflate(R.layout.view_home_list_footer, list, false);
        list.addHeaderView(header, null, false);
        list.addFooterView(footer, null, false);
        adapter = new HomeAgendaAdapter(getLayoutInflater());
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, row, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof HomeAgendaAdapter.Row) ((HomeAgendaAdapter.Row) item).open.run();
        });

        for (int id : new int[]{R.id.home_tab_lessons, R.id.home_tab_exams, R.id.home_tab_tasks}) {
            view.findViewById(id).setOnClickListener(v -> selectTab(v.getId()));
        }
        updateTabSelection();
        view.findViewById(R.id.home_start_study).setOnClickListener(v -> navigate(R.id.nav_study));
        view.findViewById(R.id.home_status).setOnClickListener(v -> model.reload());
        showDate(LocalDate.now());
        model.state().observe(getViewLifecycleOwner(), result -> {
            snapshot = result.data;
            view.findViewById(R.id.home_loading).setVisibility(result.loading && snapshot == null
                    ? View.VISIBLE : View.GONE);
            TextView status = view.findViewById(R.id.home_status);
            status.setText(result.error);
            status.setVisibility(result.error.isEmpty() ? View.GONE : View.VISIBLE);
            list.setVisibility(snapshot == null ? View.GONE : View.VISIBLE);
            view.findViewById(R.id.home_focus).setVisibility(snapshot == null ? View.GONE : View.VISIBLE);
            if (snapshot != null) render();
        });
    }

    private void selectTab(int id) {
        if (id == tab) return;
        tab = id;
        model.selectTab(id);
        updateTabSelection();
        if (snapshot != null) render();
        list.setSelection(0);
    }

    private void updateTabSelection() {
        screen.findViewById(R.id.home_tab_lessons).setSelected(tab == R.id.home_tab_lessons);
        screen.findViewById(R.id.home_tab_exams).setSelected(tab == R.id.home_tab_exams);
        screen.findViewById(R.id.home_tab_tasks).setSelected(tab == R.id.home_tab_tasks);
    }

    @Override public void onResume() {
        super.onResume();
        ReminderCoordinator.refresh(requireContext());
        model.reload();
        screen.removeCallbacks(minuteRefresh);
        screen.postDelayed(minuteRefresh, 60000);
    }

    @Override public void onPause() {
        if (screen != null) screen.removeCallbacks(minuteRefresh);
        if (activeDialog != null) activeDialog.dismiss();
        if (scheduleDialogs != null) scheduleDialogs.dismiss();
        super.onPause();
    }

    private void showDate(LocalDate day) {
        String date = day.format(DATE);
        setText(screen, R.id.home_date, date.substring(0, 1).toUpperCase(VIETNAMESE) + date.substring(1));
    }

    private void render() {
        showDate(snapshot.date);
        TextView zone = screen.findViewById(R.id.home_zone);
        zone.setText(getString(R.string.schedule_time_zone, snapshot.zone.getId()));
        zone.setVisibility(snapshot.zone.getId().equals("Asia/Ho_Chi_Minh") ? View.GONE : View.VISIBLE);

        featured.setVisibility(View.GONE);
        featured.setOnClickListener(null);
        optionalText(header, R.id.home_section_message, "");
        Instant now = Instant.now();
        if (tab == R.id.home_tab_exams) {
            renderExams(now);
        } else if (tab == R.id.home_tab_tasks) {
            renderTasks();
        } else {
            renderLessons(now);
        }

        long minutes = snapshot.focusSeconds / 60;
        String focus = minutes < 60 ? getString(R.string.home_duration_minutes, minutes)
                : getString(R.string.home_duration_hours, minutes / 60, minutes % 60);
        setText(screen, R.id.home_focus, getString(R.string.home_focus, focus));
    }

    private void renderLessons(Instant now) {
        setText(header, R.id.home_section_heading, getString(R.string.home_lessons_today));
        footer.setText(R.string.home_view_schedule);
        footer.setOnClickListener(v -> openSchedule());

        ScheduleOccurrence next = TodayAgenda.at(snapshot.lessons, now, snapshot.zone).featured;
        if (next != null) {
            Instant startsAt = TodayAgenda.start(next, snapshot.zone);
            boolean ongoing = !startsAt.isAfter(now);
            long minutes = Math.max(1, (Duration.between(now, startsAt).getSeconds() + 59) / 60);
            String badge = "";
            if (!ongoing) {
                badge = minutes >= 60 ? getString(R.string.home_hours_until, minutes / 60, minutes % 60)
                        : getString(R.string.home_minutes_until, minutes);
            }
            showFeatured(R.drawable.home_lesson_photo,
                    getString(ongoing ? R.string.home_ongoing : R.string.home_upcoming), badge,
                    next.getSchedule().getSubjectName(), "", hours(next), room(next), () -> lessonDetails(next));
        } else {
            optionalText(header, R.id.home_section_message, getString(
                    snapshot.lessons.isEmpty() ? R.string.home_no_lessons : R.string.home_finished));
        }

        List<HomeAgendaAdapter.Row> rows = new ArrayList<>();
        for (ScheduleOccurrence lesson : snapshot.lessons) {
            if (lesson == next) continue;
            rows.add(HomeAgendaAdapter.Row.event(lesson.getSchedule().getSubjectName(), room(lesson),
                    ScheduleRules.formatMinute(lesson.getStartMinute()),
                    ScheduleRules.formatMinute(lesson.getEndMinute()),
                    Color.parseColor(lesson.getSchedule().getColorHex()), () -> lessonDetails(lesson)));
        }
        adapter.setRows(rows);
    }

    private void renderExams(Instant now) {
        Exam first = snapshot.exams.isEmpty() ? null : snapshot.exams.get(0);
        boolean today = first != null && isToday(first.startsAt);
        setText(header, R.id.home_section_heading, getString(today
                ? R.string.home_exams_today : R.string.exam_home_heading));
        footer.setText(R.string.exam_view_all);
        footer.setOnClickListener(v -> openExams());
        if (!today) {
            optionalText(header, R.id.home_section_message,
                    getString(first == null ? R.string.exam_none_upcoming : R.string.home_no_exams_today));
        }
        List<HomeAgendaAdapter.Row> rows = new ArrayList<>();
        Exam highlighted = TodayAgenda.featuredExam(snapshot.exams, now);
        if (highlighted != null) {
            int status = R.string.home_nearest_exam;
            if (today) {
                status = highlighted.startsAt <= now.toEpochMilli()
                        ? R.string.home_exam_ongoing : R.string.home_exam_next_today;
            }
            showFeatured(R.drawable.home_exam_photo, getString(status), "", highlighted.subjectName,
                    highlighted.title, format(highlighted.startsAt, SHORT_DATE_TIME),
                    examRoom(highlighted), () -> openExam(highlighted));
        } else if (today) {
            optionalText(header, R.id.home_section_message, getString(R.string.home_exams_finished));
        }
        for (Exam exam : snapshot.exams) {
            if (exam == highlighted) continue;
            rows.add(HomeAgendaAdapter.Row.event(exam.subjectName, exam.title + " · " + examRoom(exam),
                    format(exam.startsAt, TIME), format(exam.endsAt(), TIME), Color.parseColor(exam.colorHex),
                    () -> openExam(exam)));
        }
        adapter.setRows(rows);
    }

    private void renderTasks() {
        boolean today = !snapshot.tasks.isEmpty() && isToday(snapshot.tasks.get(0).dueMillis);
        setText(header, R.id.home_section_heading, getString(today
                ? R.string.home_tasks_today : R.string.home_tasks_soon));
        if (!today) {
            optionalText(header, R.id.home_section_message,
                    getString(snapshot.tasks.isEmpty() ? R.string.home_no_tasks : R.string.home_no_tasks_today));
        }
        footer.setText(R.string.home_view_tasks);
        footer.setOnClickListener(v -> navigate(R.id.nav_study));

        List<HomeAgendaAdapter.Row> rows = new ArrayList<>();
        for (HomeSnapshot.Task task : snapshot.tasks) {
            String due = today ? getString(R.string.home_task_deadline_today, format(task.dueMillis, TIME))
                    : getString(R.string.home_task_deadline, format(task.dueMillis, SHORT_DATE_TIME));
            rows.add(HomeAgendaAdapter.Row.task(task.title, task.subject, due, () -> taskDetails(task)));
        }
        adapter.setRows(rows);
    }

    private boolean isToday(long millis) {
        return Instant.ofEpochMilli(millis).atZone(snapshot.zone).toLocalDate().equals(snapshot.date);
    }

    private String format(long millis, DateTimeFormatter pattern) {
        return Instant.ofEpochMilli(millis).atZone(snapshot.zone).format(pattern);
    }

    private String examRoom(Exam exam) {
        return exam.location == null || exam.location.trim().isEmpty()
                ? getString(R.string.exam_no_location) : exam.location;
    }

    private void openExam(Exam exam) {
        startActivity(new Intent(requireContext(), ExamDetailActivity.class)
                .putExtra(ExamDetailActivity.EXTRA_ID, exam.id));
    }

    private void openExams() {
        getParentFragmentManager().setFragmentResult(ScheduleFragment.REQUEST_OPEN_EXAMS, new Bundle());
        navigate(R.id.nav_schedule);
    }

    private void showFeatured(int image, String status, String badge, String title,
                              String subtitle, String time, String room, Runnable action) {
        ((ImageView) featured.findViewById(R.id.home_feature_image)).setImageResource(image);
        setText(featured, R.id.home_feature_status, status);
        optionalText(featured, R.id.home_feature_badge, badge);
        setText(featured, R.id.home_feature_title, title);
        optionalText(featured, R.id.home_feature_subtitle, subtitle);
        setText(featured, R.id.home_feature_time, time);
        setText(featured, R.id.home_feature_room, room);
        String details = status + ", " + title;
        if (!badge.isEmpty()) details += ", " + badge;
        if (!subtitle.isEmpty()) details += ", " + subtitle;
        featured.setContentDescription(details + ", " + time + ", " + room);
        featured.setOnClickListener(v -> action.run());
        featured.setVisibility(View.VISIBLE);
    }

    private void optionalText(View root, int id, String value) {
        TextView text = root.findViewById(id);
        text.setText(value);
        text.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void lessonDetails(ScheduleOccurrence lesson) {
        if (snapshot == null || model.isDeletingSchedule()) return;
        scheduleDialogs.showOccurrence(lesson, snapshot.scheduleChanges.getOrDefault(
                lesson.getSchedule().getId(), Collections.emptyList()));
    }

    private void deleteSchedule(Schedule schedule) {
        View target = screen;
        model.deleteSchedule(schedule.getId(), deleted -> {
            if (screen != target || !isAdded()) return;
            if (deleted) {
                getParentFragmentManager().setFragmentResult(ScheduleFragment.REQUEST_SCHEDULES_CHANGED, new Bundle());
            }
            Toast.makeText(requireContext(), deleted ? R.string.schedule_deleted : R.string.subject_write_error,
                    Toast.LENGTH_SHORT).show();
        });
    }

    private void taskDetails(HomeSnapshot.Task task) {
        String due = Instant.ofEpochMilli(task.dueMillis).atZone(snapshot.zone)
                .format(DateTimeFormatter.ofPattern("HH:mm, dd/MM/yyyy"));
        activeDialog = new AlertDialog.Builder(new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject))
                .setTitle(task.title).setMessage(task.subject + "\n" + getString(R.string.home_due, due)
                        + "\n" + snapshot.zone.getId() + "\n\n" + (task.description == null || task.description.trim().isEmpty()
                        ? getString(R.string.home_no_description) : task.description))
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void openSchedule() {
        if (snapshot == null) return;
        Bundle request = new Bundle();
        request.putString(ScheduleFragment.REQUEST_DATE, LocalDate.now(snapshot.zone).toString());
        getParentFragmentManager().setFragmentResult(ScheduleFragment.REQUEST_OPEN_DAY, request);
        navigate(R.id.nav_schedule);
    }
    private void navigate(int id) {
        BottomNavigationView navigation = requireActivity().findViewById(R.id.bottom_navigation);
        navigation.setSelectedItemId(id);
    }
    private String hours(ScheduleOccurrence lesson) {
        return ScheduleRules.formatMinute(lesson.getStartMinute()) + " – " + ScheduleRules.formatMinute(lesson.getEndMinute());
    }
    private String room(ScheduleOccurrence lesson) {
        return lesson.getRoom() == null || lesson.getRoom().trim().isEmpty()
                ? getString(R.string.schedule_no_room) : lesson.getRoom();
    }
    private void setText(View root, int id, String value) { ((TextView) root.findViewById(id)).setText(value); }
    @Override public void onDestroyView() {
        if (screen != null) screen.removeCallbacks(minuteRefresh);
        if (activeDialog != null) activeDialog.dismiss();
        if (scheduleDialogs != null) scheduleDialogs.dismiss();
        scheduleDialogs = null;
        activeDialog = null;
        snapshot = null;
        adapter = null;
        header = null;
        featured = null;
        footer = null;
        list = null;
        screen = null;
        super.onDestroyView();
    }
}
