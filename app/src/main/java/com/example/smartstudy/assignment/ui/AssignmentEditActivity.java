package com.example.smartstudy.assignment.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.assignment.data.AssignmentDAO;
import com.example.smartstudy.assignment.data.AssignmentRules;
import com.example.smartstudy.main.MainActivity;
import com.example.smartstudy.notifications.NotificationInbox;
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.data.SubjectDAO;
import com.example.smartstudy.subject.ui.SubjectActivity;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Màn hình thêm hoặc chỉnh sửa chi tiết một bài tập và hạn nộp. */
public final class AssignmentEditActivity extends AppCompatActivity {
    public static final String EXTRA_ASSIGNMENT_ID = "extra_assignment_id";
    public static final String EXTRA_FROM_STUDY_LIST = "extra_from_study_list";
    public static final String RESULT_START_POMODORO = "result_start_pomodoro";
    public static final String RESULT_ASSIGNMENT_ID = "result_assignment_id";
    public static final String RESULT_SUBJECT_ID = "result_subject_id";
    public static final String RESULT_GOAL_TITLE = "result_goal_title";

    private static final Locale VI_LOCALE = new Locale("vi", "VN");
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy", VI_LOCALE);

    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    private long assignmentId;
    private ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
    private List<Subject> subjects = new ArrayList<>();
    private final List<Integer> reminderValues = new ArrayList<>();

    private Spinner subjectSpinner;
    private Spinner reminderSpinner;
    private EditText titleInput;
    private EditText descriptionInput;
    private Button dateButton;
    private Button timeButton;
    private View quickTodayButton;
    private View quickTomorrowButton;
    private View quickWeekendButton;
    private View clearDueButton;
    private TextView reminderHintView;
    private TextView statusView;
    private TextView zoneNoteView;
    private View deleteButton;
    private View openPomodoroButton;
    private View saveButton;

    private String existingTitle = "";
    private boolean existingSubjectArchived;

    private String selectedPriority = Assignment.PRIORITY_MEDIUM;
    private String selectedStatus = Assignment.STATUS_TODO;
    private LocalDate selectedDate;
    private int selectedMinute = 23 * 60 + 59;

    private boolean loading;
    private boolean loaded;
    private Bundle draft;
    private AssignmentEditViewModel viewModel;
    private DatePickerDialog dateDialog;
    private TimePickerDialog timeDialog;
    private AlertDialog confirmDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_assignment_edit);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.assignment_edit_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        assignmentId = getIntent().getLongExtra(EXTRA_ASSIGNMENT_ID, 0L);
        draft = savedInstanceState;

        subjectSpinner = findViewById(R.id.assignment_input_subject);
        reminderSpinner = findViewById(R.id.assignment_input_reminder);
        titleInput = findViewById(R.id.assignment_input_title);
        descriptionInput = findViewById(R.id.assignment_input_description);
        dateButton = findViewById(R.id.assignment_input_date);
        timeButton = findViewById(R.id.assignment_input_time);
        quickTodayButton = findViewById(R.id.assignment_due_quick_today);
        quickTomorrowButton = findViewById(R.id.assignment_due_quick_tomorrow);
        quickWeekendButton = findViewById(R.id.assignment_due_quick_weekend);
        clearDueButton = findViewById(R.id.assignment_clear_due);
        reminderHintView = findViewById(R.id.assignment_reminder_hint);
        statusView = findViewById(R.id.assignment_edit_status);
        zoneNoteView = findViewById(R.id.assignment_edit_zone);
        deleteButton = findViewById(R.id.assignment_delete);
        openPomodoroButton = findViewById(R.id.assignment_open_pomodoro);
        saveButton = findViewById(R.id.assignment_save);

        TextView pageTitle = findViewById(R.id.assignment_edit_page_title);
        pageTitle.setText(assignmentId > 0 ? R.string.assignment_edit_title : R.string.assignment_add_title);
        deleteButton.setVisibility(assignmentId > 0 ? View.VISIBLE : View.GONE);

        viewModel = new ViewModelProvider(this).get(AssignmentEditViewModel.class);

        findViewById(R.id.assignment_edit_back).setOnClickListener(v -> {
            if (!viewModel.isBusy()) {
                finish();
            }
        });
        findViewById(R.id.assignment_edit_manage_subjects).setOnClickListener(v -> {
            if (!viewModel.isBusy()) {
                startActivity(new Intent(this, SubjectActivity.class));
            }
        });
        statusView.setOnClickListener(v -> {
            if (!loading && !loaded && !viewModel.isBusy()) {
                loadForm();
            }
        });

        setupPrioritySelectors();
        setupStatusSelectors();

        dateButton.setOnClickListener(v -> openDatePicker());
        timeButton.setOnClickListener(v -> openTimePicker());
        quickTodayButton.setOnClickListener(v -> applyQuickDue(LocalDate.now(zone)));
        quickTomorrowButton.setOnClickListener(v -> applyQuickDue(LocalDate.now(zone).plusDays(1)));
        quickWeekendButton.setOnClickListener(v -> applyQuickDue(
                LocalDate.now(zone).with(TemporalAdjusters.next(DayOfWeek.SUNDAY))));
        clearDueButton.setOnClickListener(v -> clearDue());
        openPomodoroButton.setOnClickListener(v -> startPomodoroForCurrent());
        saveButton.setOnClickListener(v -> save());
        deleteButton.setOnClickListener(v -> confirmDelete());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!viewModel.isBusy()) {
                    finish();
                }
            }
        });

        viewModel.result().observe(this, result -> {
            if (result == null) {
                return;
            }
            if (result.success) {
                Toast.makeText(
                        this,
                        result.deleted ? R.string.assignment_deleted : R.string.assignment_saved,
                        Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            } else {
                showStatus(result.error);
                viewModel.clearResult();
                setControlsEnabled(loaded);
            }
        });

        setControlsEnabled(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!loading && !viewModel.isBusy()) {
            if (loaded) {
                draft = captureDraft();
            }
            loadForm();
        }
    }

    private void loadForm() {
        loading = true;
        setControlsEnabled(false);
        showStatus(getString(R.string.assignment_loading));
        Context app = getApplicationContext();

        loader.execute(() -> {
            try {
                AssignmentDAO assignmentDAO = new AssignmentDAO(app);
                Assignment existing = assignmentId > 0 ? assignmentDAO.getById(assignmentId) : null;
                if (assignmentId > 0 && existing == null) {
                    throw new IllegalArgumentException(getString(R.string.assignment_not_found));
                }

                List<Subject> activeSubjects = new SubjectDAO(app).getActiveSubjects();
                boolean hasGeneralSubject = false;
                for (Subject s : activeSubjects) {
                    if (AssignmentDAO.DEFAULT_GENERAL_SUBJECT_NAME
                            .equalsIgnoreCase(s.getName().trim())) {
                        hasGeneralSubject = true;
                        break;
                    }
                }
                List<Subject> formSubjects = new ArrayList<>();
                if (!hasGeneralSubject) {
                    formSubjects.add(new Subject(
                            AssignmentRules.SUBJECT_GENERAL_UNSPECIFIED,
                            getString(R.string.assignment_subject_general),
                            null,
                            "#6C7EE1",
                            false));
                }
                formSubjects.addAll(activeSubjects);
                if (existing != null && !containsSubject(formSubjects, existing.getSubjectId())) {
                    formSubjects.add(0, new Subject(
                            existing.getSubjectId(),
                            existing.getSubjectName(),
                            null,
                            existing.getSubjectColorHex(),
                            existing.isSubjectArchived()));
                }

                ZoneId displayZone = safeZone(assignmentDAO.getTimeZoneId());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    loading = false;
                    zone = displayZone;
                    subjects = formSubjects;
                    populate(existing);
                    loaded = true;
                    setControlsEnabled(true);
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    loading = false;
                    loaded = false;
                    showStatus(failure.getMessage() == null
                            ? getString(R.string.assignment_load_error)
                            : failure.getMessage());
                    setControlsEnabled(false);
                });
            }
        });
    }

    private void populate(Assignment existing) {
        existingTitle = existing != null ? existing.getTitle() : "";
        existingSubjectArchived = existing != null && existing.isSubjectArchived();
        long preferredSubjectId = draft != null
                ? draft.getLong("subject_id", AssignmentRules.SUBJECT_GENERAL_UNSPECIFIED)
                : (existing != null
                        ? existing.getSubjectId()
                        : (subjects.isEmpty() ? AssignmentRules.SUBJECT_GENERAL_UNSPECIFIED : subjects.get(0).getId()));

        int selectedIndex = 0;
        for (int i = 0; i < subjects.size(); i++) {
            if (subjects.get(i).getId() == preferredSubjectId) {
                selectedIndex = i;
                break;
            }
        }
        subjectSpinner.setAdapter(new AssignmentSubjectAdapter(this, subjects));
        subjectSpinner.setSelection(selectedIndex);

        if (draft != null) {
            titleInput.setText(draft.getString("title", ""));
            descriptionInput.setText(draft.getString("description", ""));
            selectedPriority = draft.getString("priority", Assignment.PRIORITY_MEDIUM);
            selectedStatus = draft.getString("status", Assignment.STATUS_TODO);
            String dateStr = draft.getString("due_date", null);
            selectedDate = dateStr == null ? null : LocalDate.parse(dateStr);
            selectedMinute = draft.getInt("due_minute", 23 * 60 + 59);
        } else if (existing != null) {
            titleInput.setText(existing.getTitle());
            descriptionInput.setText(existing.getDescription() == null ? "" : existing.getDescription());
            selectedPriority = existing.getPriority();
            selectedStatus = existing.getStatus();
            if (existing.getDueAtMs() != null) {
                ZonedDateTime zdt = Instant.ofEpochMilli(existing.getDueAtMs()).atZone(zone);
                selectedDate = zdt.toLocalDate();
                selectedMinute = zdt.getHour() * 60 + zdt.getMinute();
            } else {
                selectedDate = null;
                selectedMinute = 23 * 60 + 59;
            }
        } else {
            titleInput.setText("");
            descriptionInput.setText("");
            selectedPriority = Assignment.PRIORITY_MEDIUM;
            selectedStatus = Assignment.STATUS_TODO;
            selectedDate = null;
            selectedMinute = 23 * 60 + 59;
        }

        Integer chosenRemind = existing != null ? existing.getRemindBeforeMinutes() : null;
        if (draft != null) {
            int savedRemind = draft.getInt("remind_minutes", -1);
            chosenRemind = savedRemind < 0 ? null : savedRemind;
        }
        if (selectedDate == null) {
            chosenRemind = null;
        }
        bindReminderSpinner(chosenRemind);

        updatePriorityUi();
        updateStatusUi();
        renderDuePickers();

        zoneNoteView.setText(getString(R.string.assignment_zone_note, zone.getId()));
        statusView.setVisibility(View.GONE);
        draft = null;
    }

    private void bindReminderSpinner(Integer chosen) {
        reminderValues.clear();
        reminderValues.add(null);
        for (int value : new int[]{0, 15, 30, 60, 120, 1440}) {
            reminderValues.add(value);
        }
        if (chosen != null && !reminderValues.contains(chosen)) {
            reminderValues.add(chosen);
        }

        List<String> labels = new ArrayList<>();
        for (Integer value : reminderValues) {
            labels.add(value == null
                    ? getString(R.string.assignment_remind_none)
                    : AssignmentAdapter.formatRemindLabel(this, value));
        }
        reminderSpinner.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, labels));
        int index = reminderValues.indexOf(chosen);
        reminderSpinner.setSelection(Math.max(0, index));
    }

    private void setupPrioritySelectors() {
        findViewById(R.id.assignment_priority_low).setOnClickListener(v -> {
            selectedPriority = Assignment.PRIORITY_LOW;
            updatePriorityUi();
        });
        findViewById(R.id.assignment_priority_medium).setOnClickListener(v -> {
            selectedPriority = Assignment.PRIORITY_MEDIUM;
            updatePriorityUi();
        });
        findViewById(R.id.assignment_priority_high).setOnClickListener(v -> {
            selectedPriority = Assignment.PRIORITY_HIGH;
            updatePriorityUi();
        });
    }

    private void setupStatusSelectors() {
        findViewById(R.id.assignment_status_todo_btn).setOnClickListener(v -> {
            selectedStatus = Assignment.STATUS_TODO;
            updateStatusUi();
        });
        findViewById(R.id.assignment_status_in_progress_btn).setOnClickListener(v -> {
            selectedStatus = Assignment.STATUS_IN_PROGRESS;
            updateStatusUi();
        });
        findViewById(R.id.assignment_status_done_btn).setOnClickListener(v -> {
            selectedStatus = Assignment.STATUS_DONE;
            updateStatusUi();
        });
    }

    private void updatePriorityUi() {
        styleSegment(R.id.assignment_priority_low, Assignment.PRIORITY_LOW.equals(selectedPriority));
        styleSegment(R.id.assignment_priority_medium, Assignment.PRIORITY_MEDIUM.equals(selectedPriority));
        styleSegment(R.id.assignment_priority_high, Assignment.PRIORITY_HIGH.equals(selectedPriority));
    }

    private void updateStatusUi() {
        styleSegment(R.id.assignment_status_todo_btn, Assignment.STATUS_TODO.equals(selectedStatus));
        styleSegment(R.id.assignment_status_in_progress_btn, Assignment.STATUS_IN_PROGRESS.equals(selectedStatus));
        styleSegment(R.id.assignment_status_done_btn, Assignment.STATUS_DONE.equals(selectedStatus));
        if (openPomodoroButton != null) {
            boolean showPomodoro = assignmentId > 0 && !Assignment.STATUS_DONE.equals(selectedStatus);
            openPomodoroButton.setVisibility(showPomodoro ? View.VISIBLE : View.GONE);
        }
    }

    private void styleSegment(int viewId, boolean selected) {
        TextView view = findViewById(viewId);
        view.setSelected(selected);
        view.setTextColor(ContextCompat.getColor(
                this, selected ? R.color.white : R.color.header_icon));
    }

    private void openDatePicker() {
        if (dateDialog != null) {
            dateDialog.dismiss();
        }
        LocalDate initial = selectedDate != null ? selectedDate : LocalDate.now(zone).plusDays(1);
        dateDialog = new DatePickerDialog(
                this,
                (picker, year, month, dayOfMonth) -> {
                    selectedDate = LocalDate.of(year, month + 1, dayOfMonth);
                    renderDuePickers();
                },
                initial.getYear(),
                initial.getMonthValue() - 1,
                initial.getDayOfMonth());
        dateDialog.show();
    }

    private void openTimePicker() {
        if (timeDialog != null) {
            timeDialog.dismiss();
        }
        timeDialog = new TimePickerDialog(
                this,
                (picker, hourOfDay, minute) -> {
                    if (selectedDate == null) {
                        selectedDate = LocalDate.now(zone).plusDays(1);
                    }
                    selectedMinute = hourOfDay * 60 + minute;
                    renderDuePickers();
                },
                selectedMinute / 60,
                selectedMinute % 60,
                true);
        timeDialog.show();
    }

    private void applyQuickDue(LocalDate date) {
        selectedDate = date;
        selectedMinute = 23 * 60 + 59;
        renderDuePickers();
    }

    private void clearDue() {
        selectedDate = null;
        selectedMinute = 23 * 60 + 59;
        reminderSpinner.setSelection(0);
        renderDuePickers();
    }

    private void renderDuePickers() {
        if (selectedDate == null) {
            dateButton.setText(R.string.assignment_pick_date);
            timeButton.setText(R.string.assignment_pick_time);
            clearDueButton.setVisibility(View.GONE);
            reminderSpinner.setEnabled(false);
            reminderHintView.setVisibility(View.VISIBLE);
        } else {
            dateButton.setText(selectedDate.format(DATE_FORMATTER));
            timeButton.setText(String.format(VI_LOCALE, "%02d:%02d", selectedMinute / 60, selectedMinute % 60));
            clearDueButton.setVisibility(View.VISIBLE);
            reminderSpinner.setEnabled(!loading && loaded && !viewModel.isBusy());
            reminderHintView.setVisibility(View.GONE);
        }
    }

    private void save() {
        if (!loaded || loading || viewModel.isBusy()) {
            return;
        }
        try {
            int subjectPos = subjectSpinner.getSelectedItemPosition();
            long subjectId = (subjectPos < 0 || subjectPos >= subjects.size())
                    ? 0L
                    : subjects.get(subjectPos).getId();

            Long dueAtMs = null;
            if (selectedDate != null) {
                LocalDateTime local = selectedDate.atStartOfDay().plusMinutes(selectedMinute);
                if (zone.getRules().getValidOffsets(local).isEmpty()) {
                    throw new IllegalArgumentException("Giờ này không tồn tại theo múi giờ đã chọn.");
                }
                dueAtMs = local.atZone(zone).toInstant().toEpochMilli();
            }

            int remindPos = reminderSpinner.getSelectedItemPosition();
            Integer remindMinutes = (dueAtMs == null || remindPos < 0 || remindPos >= reminderValues.size())
                    ? null
                    : reminderValues.get(remindPos);

            String title = titleInput.getText().toString();
            String description = descriptionInput.getText().toString();

            AssignmentRules.validateForSave(
                    subjectId, title, dueAtMs, selectedPriority, selectedStatus, remindMinutes);

            setControlsEnabled(false);
            showStatus(getString(R.string.assignment_saving));
            viewModel.save(
                    assignmentId,
                    subjectId,
                    title,
                    description,
                    dueAtMs,
                    selectedPriority,
                    selectedStatus,
                    remindMinutes);
        } catch (IllegalArgumentException invalid) {
            showStatus(invalid.getMessage());
        }
    }

    private void startPomodoroForCurrent() {
        if (!loaded || loading || viewModel.isBusy() || assignmentId <= 0) {
            return;
        }
        int subjectPos = subjectSpinner.getSelectedItemPosition();
        long subjectId = (subjectPos < 0 || subjectPos >= subjects.size())
                ? 0L
                : subjects.get(subjectPos).getId();
        if (existingSubjectArchived) {
            subjectId = 0L;
        }
        String typedTitle = titleInput.getText().toString().trim();
        String goalTitle = typedTitle.isEmpty() ? existingTitle : typedTitle;

        if (getIntent().getBooleanExtra(EXTRA_FROM_STUDY_LIST, false)) {
            Intent data = new Intent();
            data.putExtra(RESULT_START_POMODORO, true);
            data.putExtra(RESULT_ASSIGNMENT_ID, assignmentId);
            data.putExtra(RESULT_SUBJECT_ID, subjectId);
            data.putExtra(RESULT_GOAL_TITLE, goalTitle);
            setResult(RESULT_OK, data);
            finish();
        } else {
            if (Assignment.STATUS_TODO.equals(selectedStatus)) {
                final long idToStart = assignmentId;
                final Context app = getApplicationContext();
                loader.execute(() -> {
                    try {
                        new AssignmentDAO(app).updateStatus(idToStart, Assignment.STATUS_IN_PROGRESS);
                    } catch (Exception ignored) {
                    }
                });
            }
            Intent mainIntent = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_INBOX_KIND, NotificationInbox.Kind.POMODORO.name());
            startActivity(mainIntent);
            finish();
        }
    }

    private void confirmDelete() {
        if (!loaded || loading || viewModel.isBusy() || assignmentId <= 0) {
            return;
        }
        if (confirmDialog != null) {
            confirmDialog.dismiss();
        }
        String currentTitle = titleInput.getText().toString().trim();
        confirmDialog = new AlertDialog.Builder(
                new ContextThemeWrapper(this, R.style.Theme_SmartStudy_Subject))
                .setTitle(R.string.assignment_delete_title)
                .setMessage(getString(R.string.assignment_delete_message, currentTitle))
                .setNegativeButton(R.string.assignment_cancel, null)
                .setPositiveButton(R.string.assignment_delete_confirm, (dialog, which) -> {
                    setControlsEnabled(false);
                    viewModel.delete(assignmentId);
                })
                .show();
    }

    private Bundle captureDraft() {
        Bundle out = new Bundle();
        int subjectPos = subjectSpinner.getSelectedItemPosition();
        long subjectId = (subjectPos < 0 || subjectPos >= subjects.size())
                ? 0L
                : subjects.get(subjectPos).getId();
        out.putLong("subject_id", subjectId);
        out.putString("title", titleInput.getText().toString());
        out.putString("description", descriptionInput.getText().toString());
        out.putString("priority", selectedPriority);
        out.putString("status", selectedStatus);
        out.putString("due_date", selectedDate == null ? null : selectedDate.toString());
        out.putInt("due_minute", selectedMinute);
        int remindPos = reminderSpinner.getSelectedItemPosition();
        Integer remind = (remindPos < 0 || remindPos >= reminderValues.size())
                ? null
                : reminderValues.get(remindPos);
        out.putInt("remind_minutes", remind == null ? -1 : remind);
        return out;
    }

    private void showStatus(String message) {
        if (message == null || message.trim().isEmpty()) {
            statusView.setVisibility(View.GONE);
        } else {
            statusView.setText(message);
            statusView.setVisibility(View.VISIBLE);
        }
    }

    private void setControlsEnabled(boolean enabled) {
        boolean active = enabled && !viewModel.isBusy();
        subjectSpinner.setEnabled(active);
        titleInput.setEnabled(active);
        descriptionInput.setEnabled(active);
        dateButton.setEnabled(active);
        timeButton.setEnabled(active);
        quickTodayButton.setEnabled(active);
        quickTomorrowButton.setEnabled(active);
        quickWeekendButton.setEnabled(active);
        clearDueButton.setEnabled(active);
        reminderSpinner.setEnabled(active && selectedDate != null);
        saveButton.setEnabled(active);
        deleteButton.setEnabled(active);
        openPomodoroButton.setEnabled(active);
        findViewById(R.id.assignment_edit_back).setEnabled(!viewModel.isBusy());
        findViewById(R.id.assignment_edit_manage_subjects).setEnabled(!viewModel.isBusy());
    }

    private static boolean containsSubject(List<Subject> subjects, long id) {
        for (Subject s : subjects) {
            if (s.getId() == id) {
                return true;
            }
        }
        return false;
    }

    private static ZoneId safeZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (Exception ignored) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        if (loaded) {
            outState.putAll(captureDraft());
        } else if (draft != null) {
            outState.putAll(draft);
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (dateDialog != null) {
            dateDialog.dismiss();
        }
        if (timeDialog != null) {
            timeDialog.dismiss();
        }
        if (confirmDialog != null) {
            confirmDialog.dismiss();
        }
        loader.shutdown();
        super.onDestroy();
    }
}
