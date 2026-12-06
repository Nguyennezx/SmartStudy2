package com.example.smartstudy.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.example.smartstudy.R;

import java.util.Collections;
import java.util.List;

/** C3: nạp XML cho từng dòng và điền dữ liệu trong getView. */
final class HomeAgendaAdapter extends BaseAdapter {
    private final LayoutInflater inflater;
    private List<Row> rows = Collections.emptyList();

    HomeAgendaAdapter(LayoutInflater inflater) {
        this.inflater = inflater;
    }

    void setRows(List<Row> rows) {
        this.rows = rows;
        notifyDataSetChanged();
    }

    @Override public int getCount() { return rows.size(); }
    @Override public Row getItem(int position) { return rows.get(position); }
    @Override public long getItemId(int position) { return position; }
    @Override public int getViewTypeCount() { return 2; }
    @Override public int getItemViewType(int position) {
        return getItem(position).due == null ? 0 : 1;
    }

    @Override public View getView(int position, View view, ViewGroup parent) {
        Row row = getItem(position);
        if (row.due == null) {
            if (view == null) view = inflater.inflate(R.layout.item_home_lesson, parent, false);
            text(view, R.id.home_row_title, row.title);
            text(view, R.id.home_row_room, row.detail);
            text(view, R.id.home_row_start, row.start);
            text(view, R.id.home_row_end, row.end);
            view.findViewById(R.id.home_row_stripe).setBackgroundColor(row.color);
        } else {
            if (view == null) view = inflater.inflate(R.layout.item_home_task, parent, false);
            text(view, R.id.home_task_title, row.title);
            text(view, R.id.home_task_subject, row.detail);
            text(view, R.id.home_task_due, row.due);
        }
        return view;
    }

    private void text(View view, int id, String value) {
        ((TextView) view.findViewById(id)).setText(value);
    }

    static final class Row {
        final String title, detail, start, end, due;
        final int color;
        final Runnable open;

        private Row(String title, String detail, String start, String end, String due, int color,
                    Runnable open) {
            this.title = title;
            this.detail = detail;
            this.start = start;
            this.end = end;
            this.due = due;
            this.color = color;
            this.open = open;
        }

        static Row event(String title, String detail, String start, String end, int color, Runnable open) {
            return new Row(title, detail, start, end, null, color, open);
        }

        static Row task(String title, String subject, String due, Runnable open) {
            return new Row(title, subject, null, null, due, 0, open);
        }
    }
}
