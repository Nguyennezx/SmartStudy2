package com.example.smartstudy.schedule.ui;

import android.content.Context;
import android.content.Intent;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.example.smartstudy.R;
import com.example.smartstudy.schedule.data.Schedule;
import com.example.smartstudy.schedule.data.ScheduleException;
import com.example.smartstudy.schedule.data.ScheduleOccurrence;
import com.example.smartstudy.schedule.data.ScheduleRules;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** Hộp thoại dùng chung khi mở một buổi từ Hôm nay hoặc Lịch học. */
public final class ScheduleDialogs {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final Context theme;
    private final Consumer<Intent> openActivity;
    private final Consumer<Schedule> deleteSeries;
    private AlertDialog current;

    public ScheduleDialogs(Context context, Consumer<Intent> openActivity, Consumer<Schedule> deleteSeries) {
        theme = new ContextThemeWrapper(context, R.style.Theme_SmartStudy_Subject);
        this.openActivity = openActivity;
        this.deleteSeries = deleteSeries;
    }

    public void showOccurrence(ScheduleOccurrence occurrence, List<ScheduleException> changes) {
        Schedule schedule = occurrence.getSchedule();
        View details = LayoutInflater.from(theme).inflate(R.layout.dialog_schedule_occurrence_details, null);
        String hours = ScheduleRules.formatMinute(occurrence.getStartMinute()) + " – "
                + ScheduleRules.formatMinute(occurrence.getEndMinute());
        String teacher = schedule.getTeacherName();
        setText(details, R.id.occurrence_detail_title, schedule.getSubjectName());
        setText(details, R.id.occurrence_detail_time, theme.getString(R.string.occurrence_detail_time,
                occurrence.getDate().format(DATE), hours));
        setText(details, R.id.occurrence_detail_room, room(occurrence.getRoom()));
        setText(details, R.id.occurrence_detail_teacher, teacher == null || teacher.trim().isEmpty()
                ? theme.getString(R.string.occurrence_detail_no_teacher)
                : theme.getString(R.string.occurrence_detail_teacher, teacher));
        details.findViewById(R.id.occurrence_detail_moved)
                .setVisibility(occurrence.isMoved() ? View.VISIBLE : View.GONE);
        showNote(details, schedule.getNote());

        show(new AlertDialog.Builder(theme)
                .setView(details)
                .setNegativeButton(R.string.occurrence_detail_close, null)
                .setNeutralButton(R.string.calendar_series_manage, (dialog, which) -> showSeries(schedule, changes))
                .setPositiveButton(R.string.occurrence_title, (dialog, which) ->
                        openOccurrence(schedule, occurrence.getOriginalDate())));
    }

    public void showSeries(Schedule schedule, List<ScheduleException> changes) {
        View summary = LayoutInflater.from(theme)
                .inflate(R.layout.dialog_schedule_series_summary, null);
        String range = LocalDate.parse(schedule.getValidFrom()).format(DATE) + " – "
                + LocalDate.parse(schedule.getValidTo()).format(DATE);
        setText(summary, R.id.schedule_series_title, schedule.getSubjectName());
        setText(summary, R.id.schedule_series_summary, range + "\n" + room(schedule.getRoom()));
        List<String> options = new ArrayList<>();
        options.add(theme.getString(R.string.calendar_edit_series));
        options.add(theme.getString(R.string.calendar_delete_series));
        if (!changes.isEmpty()) options.add(theme.getString(R.string.occurrence_manage));

        show(new AlertDialog.Builder(theme)
                .setCustomTitle(summary)
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        openActivity.accept(new Intent(theme, ScheduleEditActivity.class)
                                .putExtra(ScheduleEditActivity.EXTRA_ID, schedule.getId()));
                    } else if (which == 1) {
                        confirmDelete(schedule);
                    } else {
                        showChanges(schedule, changes);
                    }
                })
                .setNegativeButton(R.string.occurrence_detail_close, null));
    }

    private void showChanges(Schedule schedule, List<ScheduleException> changes) {
        List<ScheduleException> sorted = new ArrayList<>(changes);
        sorted.sort(Comparator.comparing(change -> change.originalDate));
        String[] labels = new String[sorted.size()];
        for (int index = 0; index < sorted.size(); index++) {
            ScheduleException change = sorted.get(index);
            String original = LocalDate.parse(change.originalDate).format(DATE);
            labels[index] = change.newDate == null
                    ? theme.getString(R.string.occurrence_cancelled_row, original)
                    : theme.getString(R.string.occurrence_moved, original, LocalDate.parse(change.newDate).format(DATE));
        }
        show(new AlertDialog.Builder(theme)
                .setTitle(R.string.occurrence_manage)
                .setItems(labels, (dialog, which) ->
                        openOccurrence(schedule, LocalDate.parse(sorted.get(which).originalDate)))
                .setNegativeButton(R.string.occurrence_detail_close, null));
    }

    private void confirmDelete(Schedule schedule) {
        show(new AlertDialog.Builder(theme)
                .setTitle(R.string.calendar_delete_series)
                .setMessage(R.string.schedule_delete_message)
                .setNegativeButton(R.string.subject_cancel, null)
                .setPositiveButton(R.string.schedule_delete, (dialog, which) -> deleteSeries.accept(schedule)));
    }

    private void openOccurrence(Schedule schedule, LocalDate originalDate) {
        openActivity.accept(OccurrenceEditActivity.intent(theme, schedule.getId(), originalDate));
    }

    private String room(String room) {
        return theme.getString(R.string.occurrence_detail_room, room == null || room.trim().isEmpty()
                ? theme.getString(R.string.schedule_no_room) : room);
    }

    private void showNote(View details, String savedNote) {
        if (savedNote == null || savedNote.trim().isEmpty()) return;
        String group = "";
        List<String> noteLines = new ArrayList<>();
        for (String line : savedNote.split("\\r?\\n")) {
            int colon = line.indexOf(':');
            // Tách dòng Nhóm đã được nhập từ ảnh, giữ các dòng ghi chú còn lại.
            if (group.isEmpty() && colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Nhóm")) {
                String value = line.substring(colon + 1).trim();
                if (!value.isEmpty()) {
                    group = value;
                    continue;
                }
            }
            noteLines.add(line);
        }
        String note = String.join("\n", noteLines).trim();
        if (!group.isEmpty()) {
            setText(details, R.id.occurrence_detail_group, theme.getString(R.string.occurrence_detail_group, group));
        }
        if (!note.isEmpty()) {
            setText(details, R.id.occurrence_detail_note, theme.getString(R.string.occurrence_detail_note, note));
        }
    }

    private void setText(View root, int id, String text) {
        TextView view = root.findViewById(id);
        view.setText(text);
        view.setVisibility(View.VISIBLE);
    }

    private void show(AlertDialog.Builder dialog) {
        dismiss();
        current = dialog.show();
    }

    public void dismiss() {
        if (current != null) {
            current.dismiss();
            current = null;
        }
    }
}
