package com.example.smartstudy.exam.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamDAO;
import com.example.smartstudy.exam.data.ExamRules;
import com.example.smartstudy.schedule.ui.ScheduleSubjectAdapter;
import com.example.smartstudy.subject.data.Subject;
import com.example.smartstudy.subject.data.SubjectDAO;
import com.example.smartstudy.subject.ui.SubjectActivity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** C1-C3: ánh xạ View, listener, Spinner chọn ID, DatePicker/TimePicker, Intent. */
public final class ExamEditActivity extends AppCompatActivity {
    private static final ExecutorService loader = Executors.newSingleThreadExecutor();
    private long id;
    private ZoneId zone;
    private List<Subject> subjects = new ArrayList<>();
    private Spinner subject;
    private Spinner reminder;
    private final List<Integer> reminderValues = new ArrayList<>();
    private EditText title;
    private EditText duration;
    private EditText location;
    private EditText note;
    private Button dateButton;
    private Button timeButton;
    private LocalDate date;
    private int minute = 480;
    private boolean loading;
    private boolean loaded;
    private boolean cancelled;
    private Bundle draft;
    private ExamEditViewModel model;
    private DatePickerDialog dateDialog;
    private TimePickerDialog timeDialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_exam_edit);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.exam_edit_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        id = getIntent().getLongExtra(ExamDetailActivity.EXTRA_ID, 0);
        draft = state;
        subject = findViewById(R.id.exam_input_subject);
        reminder = findViewById(R.id.exam_input_reminder);
        title = findViewById(R.id.exam_input_title);
        duration = findViewById(R.id.exam_input_duration);
        location = findViewById(R.id.exam_input_location);
        note = findViewById(R.id.exam_input_note);
        dateButton = findViewById(R.id.exam_input_date);
        timeButton = findViewById(R.id.exam_input_time);
        ((TextView) findViewById(R.id.exam_page_title)).setText(id > 0 ? R.string.exam_edit : R.string.exam_add_title);
        model = new ViewModelProvider(this).get(ExamEditViewModel.class);
        findViewById(R.id.exam_back).setOnClickListener(v -> { if (!model.isSaving()) finish(); });
        findViewById(R.id.exam_manage_subjects).setOnClickListener(v -> startActivity(new Intent(this, SubjectActivity.class)));
        findViewById(R.id.exam_edit_error).setOnClickListener(v -> { if (!loading && !model.isSaving()) load(); });
        findViewById(R.id.exam_save).setOnClickListener(v -> save());
        dateButton.setOnClickListener(v -> {
            dateDialog = new DatePickerDialog(this, (picker, year, month, day) -> {
                date = LocalDate.of(year, month + 1, day);
                renderPickers();
            }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
            dateDialog.show();
        });
        timeButton.setOnClickListener(v -> {
            timeDialog = new TimePickerDialog(this, (picker, hour, min) -> {
                minute = hour * 60 + min;
                renderPickers();
            }, minute / 60, minute % 60, true);
            timeDialog.show();
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (!model.isSaving()) finish(); }
        });
        model.result().observe(this, message -> {
            if (message == null) return;
            if (message.isEmpty()) {
                android.widget.Toast.makeText(this, R.string.exam_saved, android.widget.Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            } else {
                error(message);
                model.clearError();
                enable(loaded);
            }
        });
        enable(false);
    }
    @Override protected void onResume() {
        super.onResume();
        if (!loading) {
            if (loaded) draft = capture();
            load();
        }
    }
    private void load() {
        loading = true;
        enable(false);
        error(getString(R.string.exam_loading));
        android.content.Context app = getApplicationContext();
        loader.execute(() -> {
            try {
                ExamDAO dao = new ExamDAO(app);
                Exam existing = id > 0 ? dao.getById(id) : null;
                if (id > 0 && existing == null) throw new IllegalArgumentException(getString(R.string.exam_no_longer_exists));
                List<Subject> available = new SubjectDAO(app).getActiveSubjects();
                ZoneId displayZone = ZoneId.of(dao.timeZone());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loading = false;
                    subjects = available;
                    zone = displayZone;
                    cancelled = existing != null && existing.cancelled;
                    populate(existing);
                    loaded = true;
                    enable(true);
                    findViewById(R.id.exam_edit_error).setVisibility(View.GONE);
                    if (available.isEmpty()) error(getString(R.string.exam_no_subject));
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loading = false;
                    error(failure instanceof IllegalArgumentException ? failure.getMessage() : "Chưa tải được form. Chạm để thử lại.");
                });
            }
        });
    }
    private void populate(Exam existing) {
        long selectedId = draft != null ? draft.getLong("subject", 0)
                : existing != null ? existing.subjectId : subjects.isEmpty() ? 0 : subjects.get(0).getId();
        int selected = -1;
        for (int index = 0; index < subjects.size(); index++) if (subjects.get(index).getId() == selectedId) selected = index;
        if (selected < 0) {
            subjects = new ArrayList<>(subjects);
            subjects.add(0, new Subject(0, getString(R.string.schedule_select_subject), null, "#6C7EE1", false));
            selected = 0;
        }
        subject.setAdapter(new ScheduleSubjectAdapter(this, subjects));
        subject.setSelection(selected);
        LocalDateTime initial = existing == null ? LocalDate.now(zone).plusDays(1).atTime(8, 0)
                : java.time.Instant.ofEpochMilli(existing.startsAt).atZone(zone).toLocalDateTime();
        date = draft == null ? initial.toLocalDate() : LocalDate.parse(draft.getString("date", initial.toLocalDate().toString()));
        minute = draft == null ? initial.getHour() * 60 + initial.getMinute() : draft.getInt("minute", 480);
        title.setText(draft == null ? existing == null ? "" : existing.title : draft.getString("title", ""));
        duration.setText(draft == null ? existing == null ? "90" : String.valueOf(existing.durationMinutes) : draft.getString("duration", "90"));
        location.setText(draft == null ? existing == null ? "" : existing.location : draft.getString("location", ""));
        note.setText(draft == null ? existing == null ? "" : existing.note : draft.getString("note", ""));
        Integer chosen = existing == null ? null : existing.reminderMinutes;
        if (draft != null) chosen = draft.getInt("reminder", -1) < 0 ? null : draft.getInt("reminder");
        reminderValues.clear();
        reminderValues.add(null);
        for (int value : new int[]{0, 15, 30, 60, 120, 1440}) reminderValues.add(value);
        if (chosen != null && !reminderValues.contains(chosen)) reminderValues.add(chosen);
        List<String> labels = new ArrayList<>();
        for (Integer value : reminderValues) labels.add(value == null ? getString(R.string.exam_no_reminder)
                : value == 0 ? getString(R.string.exam_reminder_at_start) : getString(R.string.exam_remind_before, value));
        reminder.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        reminder.setSelection(reminderValues.indexOf(chosen));
        ((TextView) findViewById(R.id.exam_form_zone)).setText(getString(R.string.schedule_time_zone, zone.getId()));
        draft = null;
        renderPickers();
    }
    private void renderPickers() {
        dateButton.setText(date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        timeButton.setText(com.example.smartstudy.schedule.data.ScheduleRules.formatMinute(minute));
    }
    private void save() {
        if (!loaded || loading || model.isSaving()) return;
        try {
            int position = subject.getSelectedItemPosition();
            long subjectId = position < 0 ? 0 : subjects.get(position).getId();
            int minutes;
            try { minutes = Integer.parseInt(duration.getText().toString().trim()); }
            catch (NumberFormatException invalid) { throw new IllegalArgumentException("Nhập thời lượng thi từ 1 đến 1440 phút."); }
            LocalDateTime local = date.atStartOfDay().plusMinutes(minute);
            if (zone.getRules().getValidOffsets(local).isEmpty()) throw new IllegalArgumentException("Giờ này không tồn tại theo múi giờ đã chọn.");
            Exam exam = new Exam(id, subjectId, title.getText().toString(), local.atZone(zone).toInstant().toEpochMilli(),
                    minutes, location.getText().toString(), note.getText().toString(),
                    reminderValues.get(reminder.getSelectedItemPosition()), cancelled);
            ExamRules.validate(exam);
            model.save(exam);
            enable(false);
            error(getString(R.string.exam_saving));
        } catch (IllegalArgumentException invalid) { error(invalid.getMessage()); }
    }
    private Bundle capture() {
        Bundle result = new Bundle();
        int position = subject.getSelectedItemPosition();
        result.putLong("subject", position < 0 ? 0 : subjects.get(position).getId());
        result.putString("date", date.toString());
        result.putInt("minute", minute);
        result.putString("title", title.getText().toString());
        result.putString("duration", duration.getText().toString());
        result.putString("location", location.getText().toString());
        result.putString("note", note.getText().toString());
        Integer selected = reminderValues.get(reminder.getSelectedItemPosition());
        result.putInt("reminder", selected == null ? -1 : selected);
        return result;
    }
    private void error(String message) {
        TextView error = findViewById(R.id.exam_edit_error);
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }
    private void enable(boolean enabled) {
        for (int control : new int[]{R.id.exam_input_subject, R.id.exam_input_title, R.id.exam_input_date,
                R.id.exam_input_time, R.id.exam_input_duration, R.id.exam_input_location,
                R.id.exam_input_note, R.id.exam_input_reminder, R.id.exam_save}) findViewById(control).setEnabled(enabled && !model.isSaving());
        findViewById(R.id.exam_back).setEnabled(!model.isSaving());
        findViewById(R.id.exam_manage_subjects).setEnabled(!model.isSaving());
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        if (loaded) state.putAll(capture());
        else if (draft != null) state.putAll(draft);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        if (dateDialog != null) dateDialog.dismiss();
        if (timeDialog != null) timeDialog.dismiss();
        super.onDestroy();
    }
}
