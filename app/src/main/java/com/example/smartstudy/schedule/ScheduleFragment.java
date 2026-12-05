package com.example.smartstudy.schedule;

import android.app.DatePickerDialog;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.smartstudy.R;
import com.example.smartstudy.schedule.data.Schedule;
import com.example.smartstudy.schedule.data.ScheduleCalendar;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import com.example.smartstudy.schedule.data.ScheduleException;
import com.example.smartstudy.schedule.data.ScheduleOccurrence;
import com.example.smartstudy.schedule.data.ScheduleRules;
import com.example.smartstudy.schedule.ui.ScheduleAdapter;
import com.example.smartstudy.schedule.ui.OccurrenceEditActivity;
import com.example.smartstudy.schedule.ui.ScheduleEditActivity;
import com.example.smartstudy.schedule.ui.ScheduleTimelineView;
import com.example.smartstudy.schedule.reminder.ReminderCoordinator;
import com.example.smartstudy.schedule.reminder.ReminderNotifications;
import com.example.smartstudy.subject.ui.SubjectActivity;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ScheduleFragment extends Fragment {
    public static final String REQUEST_OPEN_DAY = "schedule_open_day";
    public static final String REQUEST_DATE = "date";
    public static final String REQUEST_OPEN_EXAMS = "schedule_open_exams";
    private boolean examMode;
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private View screen;
    private ScheduleDAO dao;
    private TextView status;
    private ScheduleTimelineView timeline;
    private LocalDate selectedDate;
    private ZoneId displayZone = ZoneId.of("Asia/Ho_Chi_Minh");
    private boolean weekMode = true;
    private boolean busy;
    private boolean dataReady;
    private int loadVersion;
    private List<Schedule> allSchedules = new ArrayList<>();
    private java.util.Map<Long, List<ScheduleException>> exceptions = java.util.Collections.emptyMap();
    private List<ScheduleOccurrence> occurrences = new ArrayList<>();
    private DatePickerDialog dateDialog;
    private AlertDialog activeDialog;
    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> refreshReminders());
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final Runnable minuteRefresh = new Runnable() {
        @Override
        public void run() {
            if (screen != null) {
                if (!busy) {
                    renderCalendar(false);
                }
                screen.postDelayed(this, 60000);
            }
        }
    };

    public static ScheduleFragment newInstance() {
        return new ScheduleFragment();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        screen = inflater.inflate(R.layout.fragment_schedule, container, false);
        if (savedInstanceState != null) {
            String date = savedInstanceState.getString("calendar_selected_date");
            selectedDate = date == null ? null : LocalDate.parse(date);
            weekMode = savedInstanceState.getBoolean("calendar_week_mode");
        }
        examMode = savedInstanceState != null && savedInstanceState.getBoolean("exam_mode");
        dao = new ScheduleDAO(requireContext());
        status = screen.findViewById(R.id.schedule_status);
        timeline = screen.findViewById(R.id.schedule_timeline);
        timeline.setOnOccurrenceClickListener(event -> {
            if (!busy) {
                showActions(event.getSchedule(), event);
            }
        });
        screen.findViewById(R.id.schedule_add).setOnClickListener(v -> {
            if (examMode) startActivity(new Intent(requireContext(), com.example.smartstudy.exam.ui.ExamEditActivity.class));
            else openAddSchedule();
        });
        screen.findViewById(R.id.schedule_section_lessons).setOnClickListener(v -> setSection(false));
        screen.findViewById(R.id.schedule_section_exams).setOnClickListener(v -> setSection(true));
        screen.findViewById(R.id.calendar_empty_add).setOnClickListener(v -> openAddSchedule());
        screen.findViewById(R.id.calendar_more).setOnClickListener(v -> showMore());
        screen.findViewById(R.id.calendar_previous).setOnClickListener(v -> changeWeek(-1));
        screen.findViewById(R.id.calendar_next).setOnClickListener(v -> changeWeek(1));
        screen.findViewById(R.id.calendar_today).setOnClickListener(v -> {
            selectedDate = LocalDate.now(displayZone);
            loadSchedules();
        });
        screen.findViewById(R.id.calendar_week_range).setOnClickListener(v -> pickDate());
        screen.findViewById(R.id.calendar_mode_day).setOnClickListener(v -> setWeekMode(false));
        screen.findViewById(R.id.calendar_mode_week).setOnClickListener(v -> setWeekMode(true));
        setBusy(true);
        return screen;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        getParentFragmentManager().setFragmentResultListener(REQUEST_OPEN_DAY, getViewLifecycleOwner(),
                (key, request) -> {
                    String date = request.getString(REQUEST_DATE);
                    if (date == null) return;
                    try { selectedDate = LocalDate.parse(date); }
                    catch (java.time.DateTimeException invalid) { return; }
                    weekMode = false;
                    setSection(false);
                    loadSchedules();
                });
        getParentFragmentManager().setFragmentResultListener(REQUEST_OPEN_EXAMS, getViewLifecycleOwner(),
                (key, request) -> {
                    setSection(true);
                    getChildFragmentManager().setFragmentResult(
                            com.example.smartstudy.exam.ui.ExamListFragment.REQUEST_UPCOMING, new Bundle());
                });
        setSection(examMode);
    }

    private void setSection(boolean showExams) {
        examMode = showExams;
        screen.findViewById(R.id.schedule_calendar_content).setVisibility(examMode ? View.GONE : View.VISIBLE);
        screen.findViewById(R.id.exam_container).setVisibility(examMode ? View.VISIBLE : View.GONE);
        screen.findViewById(R.id.calendar_more).setVisibility(examMode ? View.GONE : View.VISIBLE);
        TextView add = screen.findViewById(R.id.schedule_add);
        add.setText(examMode ? R.string.exam_add : R.string.calendar_plus);
        add.setTextSize(examMode ? 14 : 28);
        add.setContentDescription(getString(examMode ? R.string.exam_add : R.string.schedule_add));
        add.setTooltipText(add.getContentDescription());
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) add.getLayoutParams();
        params.width = examMode ? android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                : Math.round(48 * getResources().getDisplayMetrics().density);
        params.height = examMode ? android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                : Math.round(48 * getResources().getDisplayMetrics().density);
        add.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        int horizontalPadding = examMode ? Math.round(12 * getResources().getDisplayMetrics().density) : 0;
        int verticalPadding = examMode ? Math.round(8 * getResources().getDisplayMetrics().density) : 0;
        add.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        add.setLayoutParams(params);
        add.setEnabled(examMode || !busy);
        int[] buttons = {R.id.schedule_section_lessons, R.id.schedule_section_exams};
        for (int index = 0; index < buttons.length; index++) {
            TextView button = screen.findViewById(buttons[index]);
            boolean selected = (index == 1) == examMode;
            button.setSelected(selected);
            button.setTextColor(ContextCompat.getColor(requireContext(), selected ? R.color.white : R.color.header_icon));
        }
        androidx.fragment.app.Fragment child = getChildFragmentManager().findFragmentByTag("exams");
        if (child == null && examMode) {
            child = new com.example.smartstudy.exam.ui.ExamListFragment();
            getChildFragmentManager().beginTransaction().add(R.id.exam_container, child, "exams").commitNow();
        }
        if (child != null) {
            getChildFragmentManager().beginTransaction().setMaxLifecycle(child, examMode
                    ? androidx.lifecycle.Lifecycle.State.RESUMED : androidx.lifecycle.Lifecycle.State.STARTED).commitNow();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSchedules();
        refreshReminders();
        screen.removeCallbacks(minuteRefresh);
        screen.postDelayed(minuteRefresh, 60000);
    }

    @Override
    public void onPause() {
        if (screen != null) {
            screen.removeCallbacks(minuteRefresh);
        }
        super.onPause();
    }

    private void changeWeek(int amount) {
        if (selectedDate != null) {
            selectedDate = selectedDate.plusWeeks(amount);
            loadSchedules();
        }
    }

    private void openAddSchedule() {
        if (busy) {
            return;
        }
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setTitle(R.string.schedule_add)
                .setItems(R.array.schedule_add_methods, (dialog, which) -> {
                    if (which == 0) openManualSchedule();
                    else startActivity(new Intent(requireContext(), com.example.smartstudy.schedule.ui.ImportDraftActivity.class));
                }).show();
    }

    private void openManualSchedule() {
        Intent intent = new Intent(requireContext(), ScheduleEditActivity.class);
        if (selectedDate != null) {
            intent.putExtra(ScheduleEditActivity.EXTRA_DATE, selectedDate.toString());
        }
        startActivity(intent);
    }

    private void refreshReminders() {
        if (screen == null || !isAdded()) {
            return;
        }
        View target = screen;
        ReminderCoordinator.refresh(requireContext(), state -> {
            if (!isCurrent(target)) {
                return;
            }
            View banner = target.findViewById(R.id.reminder_banner);
            TextView message = target.findViewById(R.id.reminder_status);
            TextView action = target.findViewById(R.id.reminder_action);
            banner.setVisibility(View.VISIBLE);
            action.setVisibility(View.VISIBLE);
            if (state.failed) {
                message.setText(R.string.reminder_sync_failed);
                action.setText(R.string.reminder_retry);
                action.setOnClickListener(v -> refreshReminders());
            } else if (state.upcoming == 0) {
                banner.setVisibility(View.GONE);
            } else if (!state.globallyEnabled) {
                message.setText(R.string.reminder_globally_disabled);
                action.setVisibility(View.GONE);
            } else if (!state.canPost) {
                message.setText(R.string.reminder_requires_notification);
                action.setText(R.string.reminder_enable_notifications);
                action.setOnClickListener(v -> enableNotifications());
            } else if (!state.exact) {
                message.setText(R.string.reminder_requires_exact);
                action.setText(R.string.reminder_enable_exact);
                action.setOnClickListener(v -> openExactAlarmSettings());
            } else {
                banner.setVisibility(View.GONE);
            }
        });
    }

    private void enableNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(requireContext(),
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            boolean asked = ReminderCoordinator.hasAskedNotificationPermission(requireContext());
            if (!asked || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                ReminderCoordinator.markAskedNotificationPermission(requireContext());
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
                return;
            }
        }
        Intent intent = new Intent(NotificationManagerCompat.from(requireContext()).areNotificationsEnabled()
                ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName());
        intent.putExtra(Settings.EXTRA_CHANNEL_ID, ReminderNotifications.CHANNEL);
        openSettings(intent);
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            openSettings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + requireContext().getPackageName())));
        }
    }

    private void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException unavailable) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + requireContext().getPackageName())));
            } catch (android.content.ActivityNotFoundException missing) {
                Toast.makeText(requireContext(), R.string.reminder_settings_unavailable, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void setWeekMode(boolean value) {
        weekMode = value;
        renderCalendar(true);
    }

    private void pickDate() {
        if (selectedDate == null) {
            return;
        }
        dateDialog = new DatePickerDialog(dialogContext(), (picker, year, month, day) -> {
            selectedDate = LocalDate.of(year, month + 1, day);
            loadSchedules();
        }, selectedDate.getYear(), selectedDate.getMonthValue() - 1, selectedDate.getDayOfMonth());
        dateDialog.show();
    }

    private void loadSchedules() {
        if (screen == null) {
            return;
        }
        View target = screen;
        LocalDate requestedDate = selectedDate;
        int version = ++loadVersion;
        dataReady = false;
        setBusy(true);
        screen.findViewById(R.id.calendar_empty).setVisibility(View.GONE);
        screen.findViewById(R.id.calendar_horizontal).setVisibility(View.GONE);
        if (selectedDate != null) {
            renderHeader();
        }
        timeline.setVisibility(View.GONE);
        ((TextView) screen.findViewById(R.id.calendar_summary)).setText("");
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.schedule_loading);
        status.setOnClickListener(null);
        executor.execute(() -> {
            try {
                ScheduleDAO.CalendarData data = dao.getCalendarData();
                ZoneId zone = ZoneId.of(data.timeZoneId);
                LocalDate day = requestedDate == null ? LocalDate.now(zone) : requestedDate;
                List<ScheduleOccurrence> week = ScheduleCalendar.buildWeek(
                        day, zone, data.schedules, data.exceptions);
                target.post(() -> {
                    if (!isCurrent(target) || version != loadVersion) {
                        return;
                    }
                    selectedDate = day;
                    displayZone = zone;
                    allSchedules = data.schedules;
                    exceptions = data.exceptions;
                    occurrences = week;
                    dataReady = true;
                    setBusy(false);
                    renderCalendar(true);
                });
            } catch (Exception error) {
                android.util.Log.e("ScheduleFragment", "Không tải được lịch ngày/tuần", error);
                target.post(() -> {
                    if (!isCurrent(target) || version != loadVersion) {
                        return;
                    }
                    setBusy(false);
                    timeline.setVisibility(View.GONE);
                    status.setText(R.string.schedule_load_error);
                    status.setVisibility(View.VISIBLE);
                    status.setOnClickListener(v -> loadSchedules());
                });
            }
        });
    }

    private void renderCalendar(boolean revealSelectedDay) {
        if (screen == null || selectedDate == null) {
            return;
        }
        renderHeader();
        if (busy || !dataReady) {
            return;
        }
        List<ScheduleOccurrence> visible = weekMode ? occurrences
                : ScheduleCalendar.onDate(occurrences, selectedDate);
        java.util.Set<String> unique = new java.util.HashSet<>();
        for (ScheduleOccurrence event : visible) {
            unique.add(event.getOccurrenceKey());
        }
        TextView summary = screen.findViewById(R.id.calendar_summary);
        summary.setText(getString(R.string.calendar_count, unique.size()));
        summary.setContentDescription(getString(weekMode
                ? R.string.calendar_week_count : R.string.calendar_day_count, unique.size()));
        TextView zone = screen.findViewById(R.id.calendar_zone);
        zone.setText(displayZone.getId().equals("Asia/Ho_Chi_Minh")
                ? getString(R.string.calendar_zone_vietnam)
                : getString(R.string.calendar_zone_other, displayZone.getId()));
        zone.setContentDescription(getString(R.string.schedule_time_zone, displayZone.getId()));
        status.setOnClickListener(null);
        status.setVisibility(View.GONE);
        screen.findViewById(R.id.calendar_empty).setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        ((TextView) screen.findViewById(R.id.calendar_empty_title)).setText(weekMode
                ? R.string.calendar_empty_week_title : R.string.calendar_empty_day_title);
        screen.findViewById(R.id.calendar_horizontal).setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
        timeline.setVisibility(View.VISIBLE);
        timeline.setData(selectedDate, weekMode, displayZone, occurrences);
        if (revealSelectedDay) {
            HorizontalScrollView scroll = screen.findViewById(R.id.calendar_horizontal);
            View target = screen;
            scroll.post(() -> {
                if (isCurrent(target) && timeline != null) {
                    scroll.smoothScrollTo(timeline.getSelectedOffset(), 0);
                }
            });
        }
    }

    private void renderHeader() {
        LocalDate monday = ScheduleCalendar.weekStart(selectedDate);
        LocalDate sunday = monday.plusDays(6);
        String range = monday.getMonth() == sunday.getMonth() && monday.getYear() == sunday.getYear()
                ? getString(R.string.calendar_compact_week, monday.getDayOfMonth(), sunday.getDayOfMonth(),
                        monday.getMonthValue(), monday.getYear())
                : monday.getYear() == sunday.getYear()
                        ? monday.format(DateTimeFormatter.ofPattern("dd/MM")) + " – " + sunday.format(dateFormat)
                        : monday.format(dateFormat) + " – " + sunday.format(dateFormat);
        ((TextView) screen.findViewById(R.id.calendar_week_range)).setText(range);
        screen.findViewById(R.id.calendar_week_range).setContentDescription(
                getString(R.string.calendar_choose_date) + ", " + selectedDate.format(dateFormat));
        screen.findViewById(R.id.calendar_mode_day).setSelected(!weekMode);
        screen.findViewById(R.id.calendar_mode_week).setSelected(weekMode);
        ((TextView) screen.findViewById(R.id.calendar_mode_day)).setTextColor(ContextCompat.getColor(
                requireContext(), !weekMode ? R.color.white : R.color.header_icon));
        ((TextView) screen.findViewById(R.id.calendar_mode_week)).setTextColor(ContextCompat.getColor(
                requireContext(), weekMode ? R.color.white : R.color.header_icon));
        LinearLayout days = screen.findViewById(R.id.calendar_days);
        days.removeAllViews();
        String[] labels = getResources().getStringArray(R.array.calendar_short_days);
        LocalDate today = LocalDate.now(displayZone);
        for (int i = 0; i < 7; i++) {
            LocalDate day = monday.plusDays(i);
            View chip = getLayoutInflater().inflate(R.layout.view_calendar_day, days, false);
            boolean selected = day.equals(selectedDate);
            chip.setSelected(selected);
            chip.findViewById(R.id.calendar_chip_body).setSelected(selected);
            ((TextView) chip.findViewById(R.id.calendar_chip_weekday)).setText(labels[i]);
            ((TextView) chip.findViewById(R.id.calendar_chip_date)).setText(String.valueOf(day.getDayOfMonth()));
            int textColor = ContextCompat.getColor(requireContext(),
                    selected ? R.color.white : R.color.header_title);
            ((TextView) chip.findViewById(R.id.calendar_chip_weekday)).setTextColor(textColor);
            ((TextView) chip.findViewById(R.id.calendar_chip_date)).setTextColor(textColor);
            chip.findViewById(R.id.calendar_chip_today).setVisibility(
                    day.equals(today) ? View.VISIBLE : View.GONE);
            chip.setContentDescription(day.format(dateFormat)
                    + (day.equals(today) ? ", " + getString(R.string.calendar_today) : ""));
            chip.setOnClickListener(v -> {
                selectedDate = day;
                loadSchedules();
            });
            days.addView(chip);
        }
    }

    private ContextThemeWrapper dialogContext() {
        return new ContextThemeWrapper(requireContext(), R.style.Theme_SmartStudy_Subject);
    }

    private void showMore() {
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setItems(R.array.calendar_more_actions, (dialog, which) -> {
                    if (which == 0) {
                        startActivity(new Intent(requireContext(), SubjectActivity.class));
                    } else {
                        showAllSchedules();
                    }
                })
                .show();
    }

    private void showAllSchedules() {
        if (!dataReady) {
            Toast.makeText(requireContext(), R.string.schedule_load_error, Toast.LENGTH_SHORT).show();
            return;
        }
        if (allSchedules.isEmpty()) {
            Toast.makeText(requireContext(), R.string.schedule_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        ScheduleAdapter adapter = new ScheduleAdapter(dialogContext());
        adapter.setItems(allSchedules);
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setTitle(R.string.calendar_all_schedules)
                .setAdapter(adapter, (dialog, position) -> showActions(adapter.getItem(position), null))
                .setNegativeButton(R.string.subject_cancel, null)
                .show();
    }

    private void showActions(Schedule schedule, ScheduleOccurrence occurrence) {
        String details;
        if (occurrence != null) {
            details = occurrence.getDate().format(dateFormat) + " · "
                    + ScheduleRules.formatMinute(occurrence.getStartMinute()) + "–"
                    + ScheduleRules.formatMinute(occurrence.getEndMinute()) + "\n"
                    + getString(R.string.schedule_time_zone, displayZone.getId());
        } else {
            details = LocalDate.parse(schedule.getValidFrom()).format(dateFormat) + " – "
                    + LocalDate.parse(schedule.getValidTo()).format(dateFormat);
        }
        String room = occurrence == null ? schedule.getRoom() : occurrence.getRoom();
        details += "\n" + (room == null || room.trim().isEmpty()
                ? getString(R.string.schedule_no_room) : room);
        if (schedule.getNote() != null && !schedule.getNote().trim().isEmpty()) {
            details += "\n" + schedule.getNote();
        }
        if (occurrence != null && occurrence.isMoved()) {
            details += "\n" + getString(R.string.calendar_moved);
        }
        if (occurrence != null) {
            activeDialog = new AlertDialog.Builder(dialogContext())
                    .setTitle(schedule.getSubjectName())
                    .setMessage(details)
                    .setPositiveButton(R.string.occurrence_title, (dialog, which) -> startActivity(
                            OccurrenceEditActivity.intent(requireContext(), schedule.getId(), occurrence.getOriginalDate())))
                    .setNeutralButton(R.string.calendar_series_actions, (dialog, which) -> showActions(schedule, null))
                    .setNegativeButton(R.string.subject_cancel, null)
                    .show();
            return;
        }
        details += "\n\n" + getString(R.string.calendar_series_hint);
        showSeriesActions(schedule, details);
    }

    private void showSeriesActions(Schedule schedule, String details) {
        List<ScheduleException> changes = exceptions.getOrDefault(schedule.getId(), java.util.Collections.emptyList());
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setTitle(schedule.getSubjectName())
                .setMessage(details)
                .setPositiveButton(R.string.calendar_edit_series, (dialog, which) -> startActivity(
                        new Intent(requireContext(), ScheduleEditActivity.class)
                                .putExtra(ScheduleEditActivity.EXTRA_ID, schedule.getId())))
                .setNeutralButton(changes.isEmpty() ? R.string.calendar_delete_series : R.string.calendar_series_manage,
                        (dialog, which) -> {
                            if (changes.isEmpty()) confirmDelete(schedule);
                            else showSeriesOptions(schedule, changes);
                        })
                .setNegativeButton(R.string.subject_cancel, null)
                .show();
    }

    private void showSeriesOptions(Schedule schedule, List<ScheduleException> changes) {
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setTitle(schedule.getSubjectName())
                .setItems(new String[]{getString(R.string.occurrence_manage),
                        getString(R.string.calendar_delete_series)}, (dialog, which) -> {
                    if (which == 0) showOccurrenceChanges(schedule, changes);
                    else confirmDelete(schedule);
                })
                .setNegativeButton(R.string.subject_cancel, null)
                .show();
    }

    private void showOccurrenceChanges(Schedule schedule, List<ScheduleException> changes) {
        List<ScheduleException> sorted = new ArrayList<>(changes);
        sorted.sort(java.util.Comparator.comparing(change -> change.originalDate));
        String[] labels = new String[sorted.size()];
        for (int index = 0; index < labels.length; index++) {
            ScheduleException change = sorted.get(index);
            String original = LocalDate.parse(change.originalDate).format(dateFormat);
            labels[index] = change.newDate == null
                    ? getString(R.string.occurrence_cancelled_row, original)
                    : getString(R.string.occurrence_moved, original, LocalDate.parse(change.newDate).format(dateFormat));
        }
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setTitle(R.string.occurrence_manage)
                .setItems(labels, (dialog, which) -> startActivity(OccurrenceEditActivity.intent(
                        requireContext(), schedule.getId(), LocalDate.parse(sorted.get(which).originalDate))))
                .setNegativeButton(R.string.subject_cancel, null)
                .show();
    }

    private void confirmDelete(Schedule schedule) {
        activeDialog = new AlertDialog.Builder(dialogContext())
                .setTitle(R.string.calendar_delete_series)
                .setMessage(R.string.schedule_delete_message)
                .setNegativeButton(R.string.subject_cancel, null)
                .setPositiveButton(R.string.schedule_delete, (dialog, which) -> delete(schedule))
                .show();
    }

    private void delete(Schedule schedule) {
        if (screen == null || busy) {
            return;
        }
        View target = screen;
        setBusy(true);
        executor.execute(() -> {
            try {
                if (!dao.delete(schedule.getId())) {
                    throw new IllegalStateException("Lịch không còn tồn tại.");
                }
                target.post(() -> {
                    if (isCurrent(target)) {
                        Toast.makeText(requireContext(), R.string.schedule_deleted, Toast.LENGTH_SHORT).show();
                        loadSchedules();
                        refreshReminders();
                    }
                });
            } catch (Exception error) {
                android.util.Log.e("ScheduleFragment", "Không xóa được lịch", error);
                target.post(() -> {
                    if (isCurrent(target)) {
                        setBusy(false);
                        Toast.makeText(requireContext(), R.string.subject_write_error, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private boolean isCurrent(View target) {
        return target != null && isAdded() && screen == target;
    }

    private void setBusy(boolean value) {
        busy = value;
        screen.findViewById(R.id.schedule_add).setEnabled(examMode || !value);
        screen.findViewById(R.id.calendar_empty_add).setEnabled(!value);
        screen.findViewById(R.id.calendar_more).setEnabled(!value);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        if (selectedDate != null) {
            state.putString("calendar_selected_date", selectedDate.toString());
        }
        state.putBoolean("calendar_week_mode", weekMode);
        state.putBoolean("exam_mode", examMode);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onDestroyView() {
        screen.removeCallbacks(minuteRefresh);
        if (dateDialog != null) {
            dateDialog.dismiss();
        }
        if (activeDialog != null) {
            activeDialog.dismiss();
        }
        screen = null;
        timeline = null;
        status = null;
        super.onDestroyView();
    }
}
