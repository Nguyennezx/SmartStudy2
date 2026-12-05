package com.example.smartstudy.schedule.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.smartstudy.R;
import com.example.smartstudy.schedule.data.Schedule;
import com.example.smartstudy.schedule.data.ScheduleDAO;
import com.example.smartstudy.schedule.data.ScheduleException;
import com.example.smartstudy.schedule.data.ScheduleRules;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class OccurrenceEditActivity extends AppCompatActivity {
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private ScheduleEditViewModel model;
    private Schedule schedule;
    private ScheduleException existing;
    private String original;
    private LocalDate date;
    private int start, end;
    private boolean loading;
    private EditText room;
    private android.app.Dialog dialog;

    public static Intent intent(Context context, long scheduleId, LocalDate original) {
        return new Intent(context, OccurrenceEditActivity.class)
                .putExtra("schedule_id", scheduleId).putExtra("original", original.toString());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_occurrence_edit);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.occurrence_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        original = getIntent().getStringExtra("original");
        room = findViewById(R.id.occurrence_room);
        model = new ViewModelProvider(this).get(ScheduleEditViewModel.class);
        findViewById(R.id.occurrence_back).setOnClickListener(v -> close());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { close(); }
        });
        findViewById(R.id.occurrence_date).setOnClickListener(v -> pickDate());
        findViewById(R.id.occurrence_start).setOnClickListener(v -> pickTime(false));
        findViewById(R.id.occurrence_end).setOnClickListener(v -> pickTime(true));
        findViewById(R.id.occurrence_save).setOnClickListener(v -> {
            if (end <= start) {
                message(getString(R.string.occurrence_invalid_time));
                return;
            }
            submit(new ScheduleException(schedule.getId(), original, date.toString(),
                    start, end, room.getText().toString().trim()), false);
        });
        findViewById(R.id.occurrence_cancel).setOnClickListener(v -> confirm(false));
        findViewById(R.id.occurrence_restore).setOnClickListener(v -> confirm(true));
        findViewById(R.id.occurrence_message).setOnClickListener(v -> {
            if (schedule == null && !loading && !model.isSaving()) load(state);
        });
        model.getResult().observe(this, result -> {
            if (result == null) return;
            if (result.isEmpty()) {
                setResult(RESULT_OK);
                finish();
            } else {
                model.clearError();
                message(result);
                updateControls();
            }
        });
        load(state);
    }

    private void close() {
        if (!model.isSaving()) finish();
    }

    private void load(Bundle state) {
        loading = true;
        message(getString(R.string.schedule_loading));
        long id = getIntent().getLongExtra("schedule_id", 0);
        Context app = getApplicationContext();
        LOADER.execute(() -> {
            try {
                ScheduleDAO.CalendarData data = new ScheduleDAO(app).getCalendarData();
                Schedule source = null;
                for (Schedule item : data.schedules) {
                    if (item.getId() == id) source = item;
                }
                if (source == null || original == null) throw new IllegalArgumentException();
                ScheduleException change = null;
                for (ScheduleException item : data.exceptions.getOrDefault(id, Collections.emptyList())) {
                    if (item.originalDate.equals(original)) change = item;
                }
                Schedule loaded = source;
                ScheduleException current = change;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loading = false;
                    schedule = loaded;
                    existing = current;
                    populate(state);
                    if (model.getResult().getValue() == null && model.isSaving()) {
                        message(getString(R.string.schedule_saving));
                    }
                });
            } catch (Exception error) {
                android.util.Log.e("OccurrenceEdit", "Không tải được buổi học", error);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loading = false;
                    message(getString(R.string.schedule_load_error));
                });
            }
        });
    }

    private void populate(Bundle state) {
        boolean moved = existing != null && existing.newDate != null;
        date = LocalDate.parse(moved ? existing.newDate : original);
        start = moved ? existing.startMinute : schedule.getStartMinute();
        end = moved ? existing.endMinute : schedule.getEndMinute();
        String location = moved && existing.newRoom != null ? existing.newRoom : schedule.getRoom();
        if (state != null && state.containsKey("date")) {
            date = LocalDate.parse(state.getString("date"));
            start = state.getInt("start");
            end = state.getInt("end");
            location = state.getString("room");
        }
        room.setText(location);
        ((TextView) findViewById(R.id.occurrence_subject)).setText(schedule.getSubjectName());
        ((TextView) findViewById(R.id.occurrence_original)).setText(getString(R.string.occurrence_original,
                LocalDate.parse(original).format(DATE_FORMAT), schedule.getTimeZoneId()));
        findViewById(R.id.occurrence_form).setVisibility(View.VISIBLE);
        findViewById(R.id.occurrence_cancelled).setVisibility(
                existing != null && existing.newDate == null ? View.VISIBLE : View.GONE);
        message("");
        renderPickers();
        updateControls();
    }

    private void pickDate() {
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) -> {
            date = LocalDate.of(year, month + 1, day);
            renderPickers();
        }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        dialog = picker;
        picker.show();
    }

    private void pickTime(boolean ending) {
        int minute = ending ? end : start;
        TimePickerDialog picker = new TimePickerDialog(this, (view, hour, min) -> {
            int selected = hour * 60 + min;
            if (ending) end = selected == 0 ? 1440 : selected;
            else start = selected;
            renderPickers();
        }, minute / 60 % 24, minute % 60, true);
        dialog = picker;
        picker.show();
    }

    private void renderPickers() {
        ((Button) findViewById(R.id.occurrence_date)).setText(date.format(DATE_FORMAT));
        ((Button) findViewById(R.id.occurrence_start)).setText(ScheduleRules.formatMinute(start));
        ((Button) findViewById(R.id.occurrence_end)).setText(ScheduleRules.formatMinute(end));
    }

    private void confirm(boolean restore) {
        int action = restore ? R.string.occurrence_restore : R.string.occurrence_cancel;
        dialog = new AlertDialog.Builder(this).setTitle(action)
                .setMessage(restore ? R.string.occurrence_restore_confirm : R.string.occurrence_cancel_confirm)
                .setNegativeButton(R.string.subject_cancel, null)
                .setPositiveButton(action, (window, which) -> submit(
                        new ScheduleException(schedule.getId(), original, null, null, null), restore))
                .show();
    }

    private void submit(ScheduleException change, boolean restore) {
        model.saveOccurrence(change, restore);
        message(getString(R.string.schedule_saving));
        updateControls();
    }

    private void message(String value) {
        TextView text = findViewById(R.id.occurrence_message);
        text.setText(value);
        text.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void updateControls() {
        boolean enabled = schedule != null && !model.isSaving();
        for (int id : new int[]{R.id.occurrence_date, R.id.occurrence_start, R.id.occurrence_end,
                R.id.occurrence_room, R.id.occurrence_save, R.id.occurrence_cancel, R.id.occurrence_restore}) {
            findViewById(id).setEnabled(enabled);
        }
        findViewById(R.id.occurrence_restore).setVisibility(existing == null ? View.GONE : View.VISIBLE);
        findViewById(R.id.occurrence_cancel).setVisibility(
                existing != null && existing.newDate == null ? View.GONE : View.VISIBLE);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (date != null) {
            state.putString("date", date.toString());
            state.putInt("start", start);
            state.putInt("end", end);
            state.putString("room", room.getText().toString());
        }
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}
