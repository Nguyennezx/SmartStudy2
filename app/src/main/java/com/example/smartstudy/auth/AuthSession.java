package com.example.smartstudy.auth;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import com.example.smartstudy.core.database.DatabaseHelper;
import com.example.smartstudy.notifications.NotificationInbox;
import com.example.smartstudy.study.reminder.PomodoroReminders;

/**
 * Manages the active Firebase Auth user session using SharedPreferences (with Remember Me)
 * and syncs the display name into local SQLite user_profile (id = 1).
 */
public final class AuthSession {
    private static final String PREFS_NAME = "smartstudy_auth_session";
    private static final String KEY_UID = "uid";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_DISPLAY_NAME = "display_name";
    private static final String KEY_ID_TOKEN = "id_token";
    private static final String KEY_REFRESH_TOKEN = "refresh_token";
    private static final String KEY_EXPIRES_AT = "expires_at_ms";
    private static final String KEY_REMEMBER = "remember_me";

    public static final class User {
        public final String uid;
        public final String email;
        public final String displayName;
        public final String idToken;
        public final String refreshToken;
        public final long expiresAtMs;
        public final boolean remembered;

        public User(String uid, String email, String displayName, String idToken,
                    String refreshToken, long expiresAtMs, boolean remembered) {
            this.uid = uid == null ? "" : uid;
            this.email = email == null ? "" : email;
            this.displayName = displayName == null ? "" : displayName;
            this.idToken = idToken == null ? "" : idToken;
            this.refreshToken = refreshToken == null ? "" : refreshToken;
            this.expiresAtMs = expiresAtMs;
            this.remembered = remembered;
        }

        public String effectiveName() {
            if (!displayName.trim().isEmpty()) return displayName.trim();
            int at = email.indexOf('@');
            return at > 0 ? email.substring(0, at) : "Bạn";
        }
    }

    private static User runtimeUser;

    private AuthSession() { }

    public static synchronized User getCurrentUser(Context context) {
        if (runtimeUser != null) return runtimeUser;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_REMEMBER, false)) return null;
        String uid = prefs.getString(KEY_UID, "");
        String email = prefs.getString(KEY_EMAIL, "");
        if (uid.isEmpty() || email.isEmpty()) return null;
        runtimeUser = new User(
                uid,
                email,
                prefs.getString(KEY_DISPLAY_NAME, ""),
                prefs.getString(KEY_ID_TOKEN, ""),
                prefs.getString(KEY_REFRESH_TOKEN, ""),
                prefs.getLong(KEY_EXPIRES_AT, 0L),
                true);
        return runtimeUser;
    }

    public static synchronized boolean isLoggedIn(Context context) {
        return getCurrentUser(context) != null;
    }

    public static synchronized void saveLogin(Context context, User user) {
        User previous = getCurrentUser(context);
        boolean changedAccount = previous == null || !previous.uid.equals(user.uid);
        if (changedAccount) {
            PomodoroReminders.cancel(context, NotificationInbox.owner(context));
        }
        runtimeUser = user;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        if (user.remembered) {
            editor.putBoolean(KEY_REMEMBER, true)
                    .putString(KEY_UID, user.uid)
                    .putString(KEY_EMAIL, user.email)
                    .putString(KEY_DISPLAY_NAME, user.displayName)
                    .putString(KEY_ID_TOKEN, user.idToken)
                    .putString(KEY_REFRESH_TOKEN, user.refreshToken)
                    .putLong(KEY_EXPIRES_AT, user.expiresAtMs);
        } else {
            editor.clear();
        }
        editor.apply();
        if (changedAccount) NotificationInbox.onAccountChanged(context);
        syncLocalUserProfile(context, user.effectiveName());
    }

    public static synchronized void logout(Context context) {
        PomodoroReminders.cancel(context, NotificationInbox.owner(context));
        runtimeUser = null;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply();
        NotificationInbox.onAccountChanged(context);
        syncLocalUserProfile(context, "Bạn");
    }

    private static void syncLocalUserProfile(Context context, String displayName) {
        String safeName = displayName == null || displayName.trim().isEmpty() ? "Bạn" : displayName.trim();
        try {
            SQLiteDatabase db = DatabaseHelper.getInstance(context).getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put("display_name", safeName);
            values.put("updated_at_ms", System.currentTimeMillis());
            db.update("user_profile", values, "id = 1", null);
        } catch (RuntimeException ignored) { }
    }
}
