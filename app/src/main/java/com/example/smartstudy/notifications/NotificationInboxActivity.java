package com.example.smartstudy.notifications;

import android.app.NotificationManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.smartstudy.R;
import com.example.smartstudy.assignment.ui.AssignmentEditActivity;
import com.example.smartstudy.exam.ui.ExamDetailActivity;
import com.example.smartstudy.main.MainActivity;
import com.example.smartstudy.notifications.NotificationInbox.Entry;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

public final class NotificationInboxActivity extends AppCompatActivity {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private InboxAdapter adapter;
    private TextView status;
    private String displayedOwner;
    private int loadVersion;
    private boolean opening;

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_notification_inbox);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.inbox_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        findViewById(R.id.inbox_back).setOnClickListener(view -> finish());
        ListView list = findViewById(R.id.inbox_list);
        status = findViewById(R.id.inbox_status);
        status.setOnClickListener(view -> reload());
        adapter = new InboxAdapter();
        adapter.setNotifyOnChange(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < adapter.getCount()) {
                open(adapter.getItem(position).id, displayedOwner, false);
            }
        });
        NotificationInbox.changes().observe(this, change -> reload());
        if (savedState == null) {
            Intent intent = getIntent();
            long entry = intent.getLongExtra(NotificationInbox.EXTRA_ENTRY, 0);
            if (entry > 0) open(entry, intent.getStringExtra(NotificationInbox.EXTRA_OWNER), true);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        String owner = NotificationInbox.owner(this);
        if (!owner.equals(displayedOwner)) {
            displayedOwner = owner;
            showEntries(Collections.emptyList());
        }
        int version = ++loadVersion;
        NotificationInbox.runInBackground(() -> {
            try {
                List<Entry> entries = NotificationInbox.get(this).list(owner);
                runOnUiThread(() -> {
                    if (!canRender(version, owner)) return;
                    showEntries(entries);
                    status.setText(R.string.inbox_empty);
                    status.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
                });
            } catch (RuntimeException error) {
                runOnUiThread(() -> {
                    if (!canRender(version, owner)) return;
                    status.setText(R.string.inbox_load_error);
                    status.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void showEntries(List<Entry> entries) {
        adapter.clear();
        adapter.addAll(entries);
        adapter.notifyDataSetChanged();
        adapter.setNotifyOnChange(false);
    }

    private boolean canRender(int version, String owner) {
        return !isFinishing() && !isDestroyed() && version == loadVersion
                && NotificationInbox.isCurrentOwner(this, owner);
    }

    private void open(long id, String owner, boolean fromAndroid) {
        if (opening) return;
        if (!NotificationInbox.isCurrentOwner(this, owner)) {
            if (fromAndroid) finish();
            return;
        }
        opening = true;
        NotificationInbox.runInBackground(() -> {
            Entry entry;
            try {
                entry = NotificationInbox.get(this).open(owner, id);
            } catch (RuntimeException error) {
                entry = null;
            }
            Entry result = entry;
            runOnUiThread(() -> {
                opening = false;
                if (isFinishing() || isDestroyed() || !NotificationInbox.isCurrentOwner(this, owner)) return;
                if (result == null) {
                    Toast.makeText(this, R.string.inbox_unavailable, Toast.LENGTH_SHORT).show();
                    return;
                }
                getSystemService(NotificationManager.class).cancel(result.systemTag, 0);
                startActivity(destination(result));
                if (fromAndroid) finish();
            });
        });
    }

    private Intent destination(Entry entry) {
        switch (entry.kind) {
            case EXAM:
                return new Intent(this, ExamDetailActivity.class).putExtra(ExamDetailActivity.EXTRA_ID, entry.targetId);
            case ASSIGNMENT:
                return new Intent(this, AssignmentEditActivity.class)
                        .putExtra(AssignmentEditActivity.EXTRA_ASSIGNMENT_ID, entry.targetId);
            case LESSON:
            case POMODORO:
            default:
                return new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(MainActivity.EXTRA_INBOX_KIND, entry.kind.name())
                        .putExtra(MainActivity.EXTRA_INBOX_TARGET, entry.targetId)
                        .putExtra(MainActivity.EXTRA_INBOX_TARGET_AT, entry.targetAt);
        }
    }

    private final class InboxAdapter extends ArrayAdapter<Entry> {
        InboxAdapter() { super(NotificationInboxActivity.this, R.layout.item_inbox_notification); }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            View row = recycled == null
                    ? getLayoutInflater().inflate(R.layout.item_inbox_notification, parent, false) : recycled;
            Entry entry = getItem(position);
            ZoneId zone = ZoneId.systemDefault();
            LocalDate today = LocalDate.now(zone);
            ZonedDateTime received = Instant.ofEpochMilli(entry.createdAt).atZone(zone);
            boolean sameDay = received.toLocalDate().equals(today);
            boolean showHeading = position == 0 || (!sameDay && Instant.ofEpochMilli(getItem(position - 1).createdAt)
                    .atZone(zone).toLocalDate().equals(today));
            TextView heading = row.findViewById(R.id.inbox_heading);
            ViewCompat.setAccessibilityHeading(heading, true);
            heading.setText(sameDay ? R.string.calendar_today : R.string.inbox_earlier);
            heading.setVisibility(showHeading ? View.VISIBLE : View.GONE);

            View content = row.findViewById(R.id.inbox_row_content);
            content.setBackgroundColor(getColor(entry.unread
                    ? R.color.calendar_filter_selected_background : R.color.white));
            ((ImageView) row.findViewById(R.id.inbox_icon)).setImageResource(icon(entry.kind));
            ((TextView) row.findViewById(R.id.inbox_title)).setText(entry.title);
            ((TextView) row.findViewById(R.id.inbox_body)).setText(entry.body);
            ((TextView) row.findViewById(R.id.inbox_time)).setText(sameDay ? received.format(CLOCK)
                    : received.toLocalDate().equals(today.minusDays(1)) ? getString(R.string.inbox_yesterday)
                    : received.format(DATE));
            row.findViewById(R.id.inbox_unread).setVisibility(entry.unread ? View.VISIBLE : View.INVISIBLE);
            ViewCompat.setStateDescription(content, getString(entry.unread ? R.string.inbox_unread : R.string.inbox_read));
            return row;
        }
    }

    private static int icon(NotificationInbox.Kind kind) {
        switch (kind) {
            case LESSON: return R.drawable.ic_subject_semester;
            case EXAM: return R.drawable.ic_form_book;
            case ASSIGNMENT: return R.drawable.ic_form_note;
            default: return R.drawable.ic_form_clock;
        }
    }
}
