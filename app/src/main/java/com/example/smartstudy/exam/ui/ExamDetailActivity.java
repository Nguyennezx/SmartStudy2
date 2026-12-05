package com.example.smartstudy.exam.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamRules;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

public final class ExamDetailActivity extends AppCompatActivity {
    public static final String EXTRA_ID = "exam_id";
    private ExamViewModel model;
    private long id;
    private Exam exam;
    private AlertDialog dialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_exam_detail);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.exam_detail_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        id = getIntent().getLongExtra(EXTRA_ID, 0);
        model = new ViewModelProvider(this).get(ExamViewModel.class);
        findViewById(R.id.exam_back).setOnClickListener(v -> finish());
        findViewById(R.id.exam_detail_error).setOnClickListener(v -> model.reload());
        findViewById(R.id.exam_detail_edit).setOnClickListener(v -> startActivity(
                new Intent(this, ExamEditActivity.class).putExtra(EXTRA_ID, id)));
        findViewById(R.id.exam_detail_cancel).setOnClickListener(v -> confirm(false));
        findViewById(R.id.exam_detail_delete).setOnClickListener(v -> confirm(true));
        model.state().observe(this, this::render);
    }
    @Override protected void onResume() { super.onResume(); model.reload(); }

    private void render(ExamViewModel.State state) {
        TextView error = findViewById(R.id.exam_detail_error);
        error.setText(state.busy ? getString(R.string.exam_loading) : state.error);
        error.setVisibility(state.busy || !state.error.isEmpty() ? View.VISIBLE : View.GONE);
        exam = null;
        for (Exam value : state.exams) if (value.id == id) exam = value;
        findViewById(R.id.exam_detail_content).setVisibility(exam == null ? View.GONE : View.VISIBLE);
        if (exam == null) {
            if (state.loaded && !state.busy && state.error.isEmpty()) {
                android.widget.Toast.makeText(this, R.string.exam_no_longer_exists, android.widget.Toast.LENGTH_SHORT).show();
                finish();
            }
            return;
        }
        text(R.id.exam_detail_subject, exam.subjectName);
        text(R.id.exam_detail_title, exam.title);
        text(R.id.exam_detail_state, ExamRules.relativeLabel(exam, System.currentTimeMillis(), state.zone));
        text(R.id.exam_detail_semester, exam.semesterName == null ? "" : exam.semesterName);
        text(R.id.exam_detail_time, Instant.ofEpochMilli(exam.startsAt).atZone(state.zone)
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm")) + " – "
                + Instant.ofEpochMilli(exam.endsAt()).atZone(state.zone).format(DateTimeFormatter.ofPattern("dd/MM HH:mm")));
        text(R.id.exam_detail_duration, getString(R.string.exam_minutes, exam.durationMinutes));
        text(R.id.exam_detail_location, exam.location == null || exam.location.trim().isEmpty()
                ? getString(R.string.exam_no_location) : exam.location);
        text(R.id.exam_detail_reminder, exam.reminderMinutes == null ? getString(R.string.exam_no_reminder)
                : exam.reminderMinutes == 0 ? getString(R.string.exam_reminder_at_start)
                : getString(R.string.exam_remind_before, exam.reminderMinutes));
        text(R.id.exam_detail_note, exam.note == null || exam.note.trim().isEmpty() ? getString(R.string.exam_no_note) : exam.note);
        text(R.id.exam_detail_zone, getString(R.string.schedule_time_zone, state.zone.getId()));
        text(R.id.exam_detail_cancel, getString(exam.cancelled ? R.string.exam_restore : R.string.exam_cancel));
        for (int action : new int[]{R.id.exam_detail_edit, R.id.exam_detail_cancel, R.id.exam_detail_delete}) {
            findViewById(action).setEnabled(!state.busy);
        }
    }
    private void confirm(boolean delete) {
        if (exam == null || model.state().getValue().busy) return;
        boolean restore = exam.cancelled;
        dialog = new AlertDialog.Builder(this)
                .setTitle(delete ? R.string.exam_delete : restore ? R.string.exam_restore : R.string.exam_cancel)
                .setMessage(delete ? R.string.exam_delete_confirm : restore ? R.string.exam_restore_confirm : R.string.exam_cancel_confirm)
                .setNegativeButton(R.string.subject_cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    if (delete) model.delete(id);
                    else model.cancel(id, !restore);
                }).show();
    }
    private void text(int view, String value) { ((TextView) findViewById(view)).setText(value); }
    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}
