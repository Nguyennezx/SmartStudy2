package com.example.smartstudy.exam.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamRules;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** C3: model + XML dòng + BaseAdapter, tái sử dụng convertView. */
public final class ExamAdapter extends BaseAdapter {
    private final List<Exam> items = new ArrayList<>();
    private ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
    public void setItems(List<Exam> exams, ZoneId zone) {
        items.clear();
        items.addAll(exams);
        this.zone = zone;
        notifyDataSetChanged();
    }
    @Override public int getCount() { return items.size(); }
    @Override public Exam getItem(int position) { return items.get(position); }
    @Override public long getItemId(int position) { return getItem(position).id; }
    @Override public View getView(int position, View view, ViewGroup parent) {
        if (view == null) view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_exam, parent, false);
        Exam exam = getItem(position);
        Context context = parent.getContext();
        TextView month = view.findViewById(R.id.exam_month);
        String heading = format(exam.startsAt, "'Tháng' MM, yyyy");
        month.setText(heading);
        month.setVisibility(position == 0 || !heading.equals(format(getItem(position - 1).startsAt,
                "'Tháng' MM, yyyy")) ? View.VISIBLE : View.GONE);
        text(view, R.id.exam_subject, exam.subjectName);
        text(view, R.id.exam_title, exam.title);
        text(view, R.id.exam_badge, ExamRules.relativeLabel(exam, System.currentTimeMillis(), zone));
        TextView semester = view.findViewById(R.id.exam_semester);
        semester.setText(exam.semesterName);
        semester.setVisibility(exam.semesterName == null ? View.GONE : View.VISIBLE);
        boolean sameDay = Instant.ofEpochMilli(exam.startsAt).atZone(zone).toLocalDate()
                .equals(Instant.ofEpochMilli(exam.endsAt()).atZone(zone).toLocalDate());
        String endPattern = sameDay ? "HH:mm" : "dd/MM HH:mm";
        text(view, R.id.exam_time, format(exam.startsAt, "dd/MM/yyyy · HH:mm") + " – "
                + format(exam.endsAt(), endPattern));
        text(view, R.id.exam_location, exam.location == null || exam.location.trim().isEmpty()
                ? context.getString(R.string.exam_no_location) : exam.location);
        String reminder = context.getString(R.string.exam_no_reminder);
        if (!exam.cancelled && exam.reminderMinutes != null) {
            reminder = exam.reminderMinutes == 0 ? context.getString(R.string.exam_reminder_at_start)
                    : context.getString(R.string.exam_remind_before, exam.reminderMinutes);
        }
        text(view, R.id.exam_reminder, reminder);
        view.findViewById(R.id.exam_stripe).setBackgroundColor(Color.parseColor(exam.colorHex));
        view.setAlpha(exam.cancelled ? 0.65f : 1f);
        return view;
    }
    private String format(long value, String pattern) {
        return Instant.ofEpochMilli(value).atZone(zone).format(DateTimeFormatter.ofPattern(pattern));
    }
    private void text(View view, int id, String value) { ((TextView) view.findViewById(id)).setText(value); }
}
