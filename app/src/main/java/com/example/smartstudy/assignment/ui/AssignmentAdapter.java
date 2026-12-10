package com.example.smartstudy.assignment.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.data.Assignment;
import com.example.smartstudy.assignment.data.AssignmentRules;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Adapter danh sách bài tập dùng ViewHolder pattern cho ListView. */
final class AssignmentAdapter extends BaseAdapter {
    interface Listener {
        void onToggleDone(Assignment assignment);
        void onMoreClicked(Assignment assignment);
    }

    private static final Locale VI_LOCALE = new Locale("vi", "VN");
    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("HH:mm", VI_LOCALE);
    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm", VI_LOCALE);

    private final List<Assignment> items = new ArrayList<>();
    private final Listener listener;
    private ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");

    AssignmentAdapter(Listener listener) {
        this.listener = listener;
    }

    void setItems(List<Assignment> newItems, ZoneId newZone) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        if (newZone != null) {
            zone = newZone;
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Assignment getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).getId();
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_assignment, parent, false);
            holder = new ViewHolder(convertView);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        Context context = parent.getContext();
        Assignment item = items.get(position);
        long nowMs = System.currentTimeMillis();
        boolean done = item.isDone();
        boolean overdue = AssignmentRules.isOverdue(item, nowMs);

        applyStripeColor(holder.stripe, item.getSubjectColorHex());

        holder.doneCheck.setOnCheckedChangeListener(null);
        holder.doneCheck.setChecked(done);
        holder.doneCheck.setContentDescription(
                context.getString(R.string.assignment_toggle_done_cd, item.getTitle()));
        holder.doneCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (listener != null) {
                listener.onToggleDone(item);
            }
        });

        holder.title.setText(item.getTitle());
        if (done) {
            holder.title.setPaintFlags(holder.title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            holder.title.setTextColor(ContextCompat.getColor(context, R.color.header_subtitle));
        } else {
            holder.title.setPaintFlags(holder.title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
            holder.title.setTextColor(ContextCompat.getColor(context, R.color.header_title));
        }

        holder.subject.setText(item.isSubjectArchived()
                ? context.getString(R.string.assignment_subject_archived, item.getSubjectName())
                : item.getSubjectName());

        bindPriorityBadge(context, holder.priority, item.getPriority());
        bindStatusBadge(context, holder.status, item.getStatus());

        if (item.getDueAtMs() == null) {
            int neutralColor = ContextCompat.getColor(context, R.color.header_subtitle);
            holder.due.setText(R.string.assignment_due_none);
            holder.due.setTextColor(neutralColor);
            TextViewCompat.setCompoundDrawableTintList(holder.due, ColorStateList.valueOf(neutralColor));
        } else {
            holder.due.setText(formatDueText(context, item.getDueAtMs(), overdue, nowMs));
            int dueColor = ContextCompat.getColor(
                    context,
                    overdue ? R.color.header_notification_dot : R.color.header_icon);
            holder.due.setTextColor(dueColor);
            TextViewCompat.setCompoundDrawableTintList(holder.due, ColorStateList.valueOf(dueColor));
        }

        if (!done && item.getDueAtMs() != null && item.getRemindBeforeMinutes() != null) {
            holder.reminder.setVisibility(View.VISIBLE);
            holder.reminder.setText(context.getString(
                    R.string.assignment_remind_summary,
                    formatRemindLabel(context, item.getRemindBeforeMinutes())));
        } else {
            holder.reminder.setVisibility(View.GONE);
        }

        holder.more.setOnClickListener(v -> {
            if (listener != null) {
                listener.onMoreClicked(item);
            }
        });

        return convertView;
    }

    private void applyStripeColor(View stripe, String colorHex) {
        int color;
        try {
            color = Color.parseColor(colorHex);
        } catch (IllegalArgumentException invalid) {
            color = Color.parseColor("#6C7EE1");
        }
        Drawable bg = stripe.getBackground();
        if (bg instanceof GradientDrawable) {
            GradientDrawable mutated = (GradientDrawable) bg.mutate();
            mutated.setColor(color);
            stripe.setBackground(mutated);
        } else {
            stripe.setBackgroundColor(color);
        }
    }

    private void bindPriorityBadge(Context context, TextView view, String priority) {
        switch (priority) {
            case Assignment.PRIORITY_HIGH:
                view.setText(R.string.assignment_priority_high);
                view.setBackgroundResource(R.drawable.bg_assignment_badge_high);
                view.setTextColor(ContextCompat.getColor(context, R.color.header_notification_dot));
                break;
            case Assignment.PRIORITY_LOW:
                view.setText(R.string.assignment_priority_low);
                view.setBackgroundResource(R.drawable.bg_assignment_badge_low);
                view.setTextColor(ContextCompat.getColor(context, R.color.header_icon));
                break;
            case Assignment.PRIORITY_MEDIUM:
            default:
                view.setText(R.string.assignment_priority_medium);
                view.setBackgroundResource(R.drawable.bg_assignment_badge_medium);
                view.setTextColor(ContextCompat.getColor(context, R.color.header_title));
                break;
        }
    }

    private void bindStatusBadge(Context context, TextView view, String status) {
        switch (status) {
            case Assignment.STATUS_DONE:
                view.setText(R.string.assignment_status_done);
                view.setBackgroundResource(R.drawable.bg_assignment_badge_done);
                view.setTextColor(ContextCompat.getColor(context, R.color.PeriwinkleBlue));
                break;
            case Assignment.STATUS_IN_PROGRESS:
                view.setText(R.string.assignment_status_in_progress);
                view.setBackgroundResource(R.drawable.bg_assignment_badge_low);
                view.setTextColor(ContextCompat.getColor(context, R.color.PeriwinkleBlue));
                break;
            case Assignment.STATUS_TODO:
            default:
                view.setText(R.string.assignment_status_todo);
                view.setBackgroundResource(R.drawable.bg_subject_semester_badge);
                view.setTextColor(ContextCompat.getColor(context, R.color.header_icon));
                break;
        }
    }

    private String formatDueText(Context context, long dueAtMs, boolean overdue, long nowMs) {
        ZonedDateTime dueZoned = Instant.ofEpochMilli(dueAtMs).atZone(zone);
        LocalDate dueDate = dueZoned.toLocalDate();
        LocalDate today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
        String fullDateTime = dueZoned.format(DATE_TIME_FORMATTER);
        if (overdue) {
            return context.getString(R.string.assignment_due_overdue, fullDateTime);
        }
        if (dueDate.equals(today)) {
            return context.getString(R.string.assignment_due_today, dueZoned.format(TIME_FORMATTER));
        }
        if (dueDate.equals(today.plusDays(1))) {
            return context.getString(R.string.assignment_due_tomorrow, dueZoned.format(TIME_FORMATTER));
        }
        return context.getString(R.string.assignment_due_date, fullDateTime);
    }

    static String formatRemindLabel(Context context, int minutes) {
        if (minutes == 0) {
            return context.getString(R.string.assignment_remind_at_due);
        }
        if (minutes == 60) {
            return context.getString(R.string.assignment_remind_1h);
        }
        if (minutes == 120) {
            return context.getString(R.string.assignment_remind_2h);
        }
        if (minutes == 1440) {
            return context.getString(R.string.assignment_remind_1d);
        }
        return context.getString(R.string.assignment_remind_minutes, minutes);
    }

    private static final class ViewHolder {
        final View stripe;
        final CheckBox doneCheck;
        final TextView title;
        final TextView subject;
        final TextView priority;
        final TextView status;
        final TextView due;
        final TextView reminder;
        final TextView more;

        ViewHolder(View root) {
            stripe = root.findViewById(R.id.assignment_item_stripe);
            doneCheck = root.findViewById(R.id.assignment_item_done);
            title = root.findViewById(R.id.assignment_item_title);
            subject = root.findViewById(R.id.assignment_item_subject);
            priority = root.findViewById(R.id.assignment_item_priority);
            status = root.findViewById(R.id.assignment_item_status);
            due = root.findViewById(R.id.assignment_item_due);
            reminder = root.findViewById(R.id.assignment_item_reminder);
            more = root.findViewById(R.id.assignment_item_more);
        }
    }
}
