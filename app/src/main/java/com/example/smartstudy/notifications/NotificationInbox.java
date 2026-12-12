package com.example.smartstudy.notifications;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.smartstudy.R;
import com.example.smartstudy.auth.AuthSession;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local inbox. The account key is part of every read, update, and event identity. */
public final class NotificationInbox extends SQLiteOpenHelper {
    public enum Kind { LESSON, EXAM, ASSIGNMENT, POMODORO }

    static final class Entry {
        final long id, targetId, targetAt, createdAt;
        final Kind kind;
        final String title, body, systemTag;
        final boolean unread;

        Entry(long id, Kind kind, long targetId, long targetAt, String title, String body,
              long createdAt, boolean unread, String systemTag) {
            this.id = id;
            this.kind = kind;
            this.targetId = targetId;
            this.targetAt = targetAt;
            this.title = title;
            this.body = body;
            this.createdAt = createdAt;
            this.unread = unread;
            this.systemTag = systemTag;
        }
    }

    public static final String EXTRA_OWNER = "notification_owner";
    static final String EXTRA_ENTRY = "notification_entry";
    private static final String TAG = "SmartStudyInbox";
    private static final String TABLE = "inbox";
    private static final String[] COLUMNS = {"id", "kind", "target_id", "target_at_ms",
            "title", "body", "created_at_ms", "is_read", "system_tag"};
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final MutableLiveData<Long> CHANGES = new MutableLiveData<>();
    private static NotificationInbox instance;

    private NotificationInbox(Context context) {
        super(context.getApplicationContext(), "smartstudy_notifications.db", null, 1);
    }

    static synchronized NotificationInbox get(Context context) {
        if (instance == null) instance = new NotificationInbox(context);
        return instance;
    }

    public static String owner(Context context) {
        AuthSession.User user = AuthSession.getCurrentUser(context);
        return user == null ? "guest" : "uid:" + user.uid;
    }

    public static boolean isCurrentOwner(Context context, String expected) {
        return expected != null && expected.equals(owner(context));
    }

    public static LiveData<Long> changes() { return CHANGES; }

    public static void runInBackground(Runnable task) { IO.execute(task); }

    public static boolean hasUnread(Context context, String owner) {
        try (Cursor cursor = get(context).getReadableDatabase().query(TABLE, new String[]{"id"},
                "owner = ? AND is_read = 0", new String[]{owner}, null, null, null, "1")) {
            return cursor.moveToFirst();
        }
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE inbox (id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, "
                + "event_key TEXT NOT NULL, kind TEXT NOT NULL, target_id INTEGER NOT NULL, "
                + "target_at_ms INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, "
                + "created_at_ms INTEGER NOT NULL, is_read INTEGER NOT NULL DEFAULT 0, "
                + "system_tag TEXT NOT NULL, UNIQUE(owner, kind, event_key))");
        db.execSQL("CREATE INDEX inbox_unread ON inbox(owner, is_read)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Missing notification inbox migration");
    }

    List<Entry> list(String owner) {
        List<Entry> entries = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(TABLE, COLUMNS,
                "owner = ?", new String[]{owner}, null, null, "created_at_ms DESC, id DESC")) {
            while (cursor.moveToNext()) entries.add(read(cursor));
        }
        return entries;
    }

    Entry open(String owner, long id) {
        String selection = "owner = ? AND id = ?";
        String[] args = {owner, String.valueOf(id)};
        Entry entry;
        try (Cursor cursor = getReadableDatabase().query(TABLE, COLUMNS, selection, args,
                null, null, null, "1")) {
            if (!cursor.moveToFirst()) return null;
            entry = read(cursor);
        }
        if (entry.unread) {
            ContentValues values = new ContentValues();
            values.put("is_read", 1);
            getWritableDatabase().update(TABLE, values, selection, args);
            changed();
        }
        return entry;
    }

    private Entry read(Cursor cursor) {
        return new Entry(cursor.getLong(0), Kind.valueOf(cursor.getString(1)), cursor.getLong(2),
                cursor.getLong(3), cursor.getString(4), cursor.getString(5), cursor.getLong(6),
                cursor.getInt(7) == 0, cursor.getString(8));
    }

    public static boolean send(Context context, String owner, Kind kind, String key, long targetId,
                               long targetAt, String title, String body, long createdAt,
                               String channel, String systemTag, boolean postToAndroid) {
        synchronized (AuthSession.class) {
            if (!isCurrentOwner(context, owner)) return false;
            ContentValues values = new ContentValues();
            values.put("owner", owner);
            values.put("event_key", key);
            values.put("kind", kind.name());
            values.put("target_id", targetId);
            values.put("target_at_ms", targetAt);
            values.put("title", title);
            values.put("body", body);
            values.put("created_at_ms", createdAt);
            values.put("system_tag", systemTag);
            long id = get(context).getWritableDatabase().insertWithOnConflict(
                    TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE);
            if (id < 0) return true;
            changed();
            if (postToAndroid) {
                post(context, id, owner, channel, systemTag, title, body, createdAt);
            }
            return true;
        }
    }

    private static void post(Context context, long id, String owner, String channel, String tag,
                             String title, String body, long createdAt) {
        Intent intent = new Intent(context, NotificationInboxActivity.class)
                .setData(Uri.parse("smartstudy://notification/" + id))
                .putExtra(EXTRA_OWNER, owner)
                .putExtra(EXTRA_ENTRY, id);
        PendingIntent open = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder notification = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_schedule_notification)
                .setColor(ContextCompat.getColor(context, R.color.PeriwinkleBlue))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open)
                .setWhen(createdAt)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        try {
            context.getSystemService(NotificationManager.class).notify(tag, 0, notification.build());
        } catch (SecurityException permissionRevoked) {
            // The entry is still available in the inbox.
        }
    }

    public static void onAccountChanged(Context context) {
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            for (StatusBarNotification notification : manager.getActiveNotifications()) {
                String tag = notification.getTag();
                if (tag != null && (tag.startsWith("schedule:") || tag.startsWith("exam:")
                        || tag.startsWith("assignment:") || tag.startsWith("pomodoro:"))) {
                    manager.cancel(tag, notification.getId());
                }
            }
        } catch (RuntimeException failure) {
            Log.w(TAG, "Không dọn được thông báo Android cũ", failure);
        }
        changed();
    }

    static void changed() { CHANGES.postValue(SystemClock.elapsedRealtimeNanos()); }
}
