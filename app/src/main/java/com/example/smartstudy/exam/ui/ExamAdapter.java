package com.example.smartstudy.exam.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import com.example.smartstudy.R;
import com.example.smartstudy.exam.data.Exam;
import com.example.smartstudy.exam.data.ExamRules;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** C3: model + XML dòng + BaseAdapter, tái sử dụng convertView. */
public final class ExamAdapter extends BaseAdapter {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DAY_WITH_YEAR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("'Tháng' MM, yyyy");
    private final List<Exam> items = new ArrayList<>();
    private ZoneId zone;
    private LocalDate today;
    private int filter;
    private long now;

    public void setItems(List<Exam> exams, ZoneId zone, int filter, long now) {
        items.clear();
        items.addAll(exams);
        this.zone = zone;
        this.filter = filter;
        this.now = now;
        today = at(now).toLocalDate();
        notifyDataSetChanged();
    }
    @Override public int getCount() { return items.size(); }
    @Override public Exam getItem(int position) { return items.get(position); }
    @Override public long getItemId(int position) {
        return position >= 0 && position < getCount() ? getItem(position).id : AdapterView.INVALID_ROW_ID;
    }
    @Override public boolean hasStableIds() { return true; }

    @Override public View getView(int position, View view, ViewGroup parent) {
        if (view == null) view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_exam, parent, false);
        Exam exam = getItem(position);
        Context context = parent.getContext();
        ZonedDateTime start = at(exam.startsAt);
        ZonedDateTime end = at(exam.endsAt());
        LocalDate date = start.toLocalDate();

        TextView headingView = view.findViewById(R.id.exam_group_heading);
        ViewCompat.setAccessibilityHeading(headingView, true);
        String heading = heading(context, date);
        boolean startsGroup = position == 0
                || !heading.equals(heading(context, at(getItem(position - 1).startsAt).toLocalDate()));
        headingView.setText(heading);
        headingView.setVisibility(startsGroup ? View.VISIBLE : View.GONE);

        boolean nearest = filter == ExamRules.UPCOMING && position == 0;
        View card = view.findViewById(R.id.exam_card);
        card.setBackgroundResource(nearest ? R.drawable.bg_home_featured : R.drawable.bg_calendar_outline);
        card.setAlpha(exam.cancelled ? 0.75f : 1f);
        TextView badge = view.findViewById(R.id.exam_badge);
        badge.setText(exam.startsAt <= now ? R.string.exam_in_progress : R.string.exam_nearest);
        badge.setVisibility(nearest ? View.VISIBLE : View.GONE);

        TextView day = view.findViewById(R.id.exam_day);
        day.setText(date.format(date.getYear() == today.getYear() ? DAY : DAY_WITH_YEAR));
        TextView subject = view.findViewById(R.id.exam_subject);
        subject.setText(exam.subjectName);
        TextView title = view.findViewById(R.id.exam_title);
        title.setText(exam.title);
        title.setVisibility(exam.title.equalsIgnoreCase(exam.subjectName) ? View.GONE : View.VISIBLE);

        String time = start.format(TIME) + " – "
                + end.format(date.equals(end.toLocalDate()) ? TIME : DAY_TIME);
        TextView details = view.findViewById(R.id.exam_time);
        details.setText(exam.location == null || exam.location.trim().isEmpty() ? time
                : context.getString(R.string.exam_row_time_place, time, exam.location));
        return view;
    }

    private String heading(Context context, LocalDate date) {
        if (filter != ExamRules.UPCOMING) return date.format(MONTH);
        switch (ExamRules.upcomingGroup(date, today)) {
            case TODAY: return context.getString(R.string.calendar_today);
            case TOMORROW: return context.getString(R.string.exam_group_tomorrow);
            case THIS_WEEK: return context.getString(R.string.exam_group_this_week);
            case NEXT_WEEK: return context.getString(R.string.exam_group_next_week);
            default: return context.getString(R.string.exam_group_later);
        }
    }

    private ZonedDateTime at(long millis) { return Instant.ofEpochMilli(millis).atZone(zone); }
}
