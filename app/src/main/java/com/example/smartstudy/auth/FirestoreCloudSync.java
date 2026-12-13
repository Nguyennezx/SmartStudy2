package com.example.smartstudy.auth;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NoConnectionError;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.TimeoutError;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.Volley;
import com.example.smartstudy.BuildConfig;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLException;

/**
 * Syncs the complete SmartStudy SQLite snapshot per user (users/{uid}/sync/backup)
 * directly to Cloud Firestore REST API using Volley + Firebase Auth Bearer idToken.
 * Uses deterministic content hashing so any local change auto-saves immediately
 * without wasted writes or stale cooldown skips.
 */
public final class FirestoreCloudSync {
    private static final String TAG = "SmartStudySync";
    private static final String PREFS_NAME = "smartstudy_cloud_sync";
    private static final String KEY_LAST_UID = "last_synced_uid";
    private static final String KEY_LAST_SYNC_MS = "last_synced_at_ms";
    private static final String KEY_LAST_HASH = "last_synced_hash";

    private static RequestQueue sharedQueue;
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean AUTO_UPLOAD_IN_FLIGHT = new AtomicBoolean(false);

    public interface SyncCallback {
        void onComplete(boolean success, String message);
    }

    private final Context context;
    private final RequestQueue queue;
    private final FirebaseAuthVolleyClient authClient;
    private final Handler mainHandler;
    private final String projectId;

    public FirestoreCloudSync(Context context) {
        this.context = context.getApplicationContext();
        this.queue = getQueue(this.context);
        this.authClient = new FirebaseAuthVolleyClient(this.context);
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.projectId = BuildConfig.FIREBASE_PROJECT_ID == null
                ? "" : BuildConfig.FIREBASE_PROJECT_ID.trim();
    }

    private static synchronized RequestQueue getQueue(Context context) {
        if (sharedQueue == null) {
            sharedQueue = Volley.newRequestQueue(context.getApplicationContext());
        }
        return sharedQueue;
    }

    public static String documentUrl(String projectId, String uid) {
        return "https://firestore.googleapis.com/v1/projects/"
                + projectId
                + "/databases/(default)/documents/users/"
                + uid
                + "/sync/backup";
    }

    public static long getLastSyncedAtMs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_SYNC_MS, 0L);
    }

    public static String getLastSyncedUid(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_UID, "");
    }

    static String getLastSyncedHash(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_HASH, "");
    }

    private void recordSynced(String uid, String contentHash) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_UID, uid == null ? "" : uid)
                .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
                .putString(KEY_LAST_HASH, contentHash == null ? "" : contentHash)
                .apply();
    }

    static boolean shouldUploadForHash(String currentUid, String lastUid,
                                       String currentHash, String lastHash) {
        if (currentUid == null || currentUid.isEmpty()) return false;
        if (currentHash == null || currentHash.isEmpty()) return true;
        if (!currentUid.equals(lastUid)) return true;
        return !currentHash.equals(lastHash);
    }

    public boolean isConfigured() {
        return !projectId.isEmpty() && authClient.hasApiKey();
    }

    /**
     * Called right after login or registration:
     * 1. Downloads users/{uid}/sync/backup if it exists -> restores into local SQLite.
     * 2. If 404 (brand-new cloud user): clears stale data from any OTHER account first,
     *    then uploads the user's current local state as their initial cloud backup.
     */
    public void syncOnLogin(AuthSession.User user, SyncCallback callback) {
        if (user == null || user.uid.isEmpty() || !isConfigured()) {
            notifyMain(callback, false, "Chưa cấu hình đồng bộ đám mây.");
            return;
        }
        withValidToken(user, new FirebaseAuthVolleyClient.AuthCallback() {
            @Override
            public void onSuccess(AuthSession.User validUser) {
                downloadBackup(validUser, callback);
            }

            @Override
            public void onError(String message) {
                notifyMain(callback, false, message);
            }
        });
    }

    /** Uploads current local SQLite snapshot unconditionally to Firestore for the signed-in user. */
    public void uploadNow(AuthSession.User user, SyncCallback callback) {
        if (user == null || user.uid.isEmpty() || !isConfigured()) {
            notifyMain(callback, false, "Chưa đăng nhập hoặc chưa cấu hình Firestore.");
            return;
        }
        withValidToken(user, new FirebaseAuthVolleyClient.AuthCallback() {
            @Override
            public void onSuccess(AuthSession.User validUser) {
                performUpload(validUser, null, callback);
            }

            @Override
            public void onError(String message) {
                notifyMain(callback, false, message);
            }
        });
    }

    /**
     * Auto-saves to Firestore only when local data actually changed since the last
     * successful sync for the signed-in user. Safe to call on onResume / onStop / checkpoints.
     */
    public void syncIfDirty(SyncCallback callback) {
        AuthSession.User user = AuthSession.getCurrentUser(context);
        if (user == null || user.uid.isEmpty() || !isConfigured()) return;
        if (!AUTO_UPLOAD_IN_FLIGHT.compareAndSet(false, true)) return;

        IO_EXECUTOR.execute(() -> {
            LocalDataSnapshot.ExportResult exported;
            try {
                exported = LocalDataSnapshot.exportAll(context);
            } catch (Exception e) {
                AUTO_UPLOAD_IN_FLIGHT.set(false);
                Log.e(TAG, "Failed to export snapshot for auto-sync", e);
                notifyMain(callback, false, "Không thể đóng gói dữ liệu cục bộ.");
                return;
            }

            String lastUid = getLastSyncedUid(context);
            String lastHash = getLastSyncedHash(context);
            if (!shouldUploadForHash(user.uid, lastUid, exported.contentHash, lastHash)) {
                AUTO_UPLOAD_IN_FLIGHT.set(false);
                notifyMain(callback, true, "Dữ liệu đã đồng bộ.");
                return;
            }

            withValidToken(user, new FirebaseAuthVolleyClient.AuthCallback() {
                @Override
                public void onSuccess(AuthSession.User validUser) {
                    performUpload(validUser, exported, (success, message) -> {
                        AUTO_UPLOAD_IN_FLIGHT.set(false);
                        if (!success) {
                            Log.w(TAG, "Auto-sync failed (will retry next time): " + message);
                        }
                        notifyMain(callback, success, message);
                    });
                }

                @Override
                public void onError(String message) {
                    AUTO_UPLOAD_IN_FLIGHT.set(false);
                    Log.w(TAG, "Auto-sync token refresh failed: " + message);
                    notifyMain(callback, false, message);
                }
            });
        });
    }

    /** Convenience wrapper for background auto-save triggers. */
    public void uploadQuietlyIfSignedIn(boolean force) {
        if (force) {
            AuthSession.User user = AuthSession.getCurrentUser(context);
            if (user == null || user.uid.isEmpty() || !isConfigured()) return;
            uploadNow(user, null);
        } else {
            syncIfDirty(null);
        }
    }

    private void downloadBackup(AuthSession.User user, SyncCallback callback) {
        String url = documentUrl(projectId, user.uid);
        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.GET, url, null,
                response -> IO_EXECUTOR.execute(() -> {
                    try {
                        JSONObject fields = response.optJSONObject("fields");
                        JSONObject payloadField = fields == null ? null : fields.optJSONObject("payloadJson");
                        String payload = payloadField == null ? "" : payloadField.optString("stringValue", "");
                        if (!payload.trim().isEmpty()) {
                            LocalDataSnapshot.restoreAll(context, payload);
                            // Keep the freshly authenticated display name in sync.
                            AuthSession.saveLogin(context, user);
                        }
                        String restoredHash = "";
                        try {
                            restoredHash = LocalDataSnapshot.exportAll(context).contentHash;
                        } catch (Exception ignored) { }
                        recordSynced(user.uid, restoredHash);
                        notifyMain(callback, true, "Đã tải dữ liệu tài khoản từ đám mây.");
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to restore cloud snapshot", e);
                        notifyMain(callback, false, "Không thể khôi phục dữ liệu đám mây.");
                    }
                }),
                error -> {
                    int status = error.networkResponse == null ? -1 : error.networkResponse.statusCode;
                    if (status == 404) {
                        // First time this user syncs to Firestore.
                        IO_EXECUTOR.execute(() -> {
                            String previousUid = getLastSyncedUid(context);
                            if (!previousUid.isEmpty() && !previousUid.equals(user.uid)) {
                                LocalDataSnapshot.clearAllUserData(context);
                                AuthSession.saveLogin(context, user);
                            }
                            performUpload(user, null, callback);
                        });
                    } else {
                        logHttpError("downloadBackup", error);
                        notifyMain(callback, false, mapFirestoreError(error));
                    }
                }) {
            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                headers.put("Authorization", "Bearer " + user.idToken);
                return headers;
            }
        };
        request.setRetryPolicy(new DefaultRetryPolicy(15_000, 1, 1.0f));
        queue.add(request);
    }

    private void performUpload(AuthSession.User user,
                               LocalDataSnapshot.ExportResult preExported,
                               SyncCallback callback) {
        IO_EXECUTOR.execute(() -> {
            LocalDataSnapshot.ExportResult exported;
            JSONObject body;
            try {
                exported = preExported != null ? preExported : LocalDataSnapshot.exportAll(context);
                JSONObject fields = new JSONObject();
                fields.put("version", intField(2));
                fields.put("updatedAtMs", intField(System.currentTimeMillis()));
                fields.put("email", stringField(user.email));
                fields.put("displayName", stringField(user.effectiveName()));
                fields.put("subjectCount", intField(exported.subjectCount));
                fields.put("scheduleCount", intField(exported.scheduleCount));
                fields.put("examCount", intField(exported.examCount));
                fields.put("studySessionCount", intField(exported.studySessionCount));
                fields.put("postureSessionCount", intField(exported.postureSessionCount));
                fields.put("payloadJson", stringField(exported.payloadJson));
                body = new JSONObject();
                body.put("fields", fields);
            } catch (Exception e) {
                Log.e(TAG, "Failed to pack snapshot JSON", e);
                notifyMain(callback, false, "Không thể đóng gói dữ liệu cục bộ.");
                return;
            }

            // Native HTTP PATCH is the official Firestore REST API v1 documents.patch method (supported on Android minSdk 27+).
            String url = documentUrl(projectId, user.uid);
            final String syncedHash = exported.contentHash;
            JsonObjectRequest request = new JsonObjectRequest(
                    Request.Method.PATCH, url, body,
                    response -> {
                        recordSynced(user.uid, syncedHash);
                        notifyMain(callback, true, "Đã đồng bộ dữ liệu lên Cloud Firestore.");
                    },
                    error -> {
                        logHttpError("performUpload", error);
                        notifyMain(callback, false, mapFirestoreError(error));
                    }) {
                @Override
                public Map<String, String> getHeaders() {
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Authorization", "Bearer " + user.idToken);
                    return headers;
                }
            };
            request.setRetryPolicy(new DefaultRetryPolicy(15_000, 1, 1.0f));
            queue.add(request);
        });
    }

    private void withValidToken(AuthSession.User user, FirebaseAuthVolleyClient.AuthCallback callback) {
        if (!user.idToken.isEmpty() && System.currentTimeMillis() + 60_000L < user.expiresAtMs) {
            callback.onSuccess(user);
            return;
        }
        if (user.refreshToken.isEmpty()) {
            callback.onError("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
            return;
        }
        authClient.refreshIdToken(user, new FirebaseAuthVolleyClient.AuthCallback() {
            @Override
            public void onSuccess(AuthSession.User refreshed) {
                AuthSession.saveLogin(context, refreshed);
                callback.onSuccess(refreshed);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    private static void logHttpError(String op, VolleyError error) {
        try {
            if (error != null && error.networkResponse != null) {
                String body = error.networkResponse.data == null
                        ? ""
                        : new String(error.networkResponse.data, StandardCharsets.UTF_8);
                Log.e(TAG, op + " HTTP " + error.networkResponse.statusCode + ": " + body);
            } else {
                Log.e(TAG, op + " failed: " + error, error == null ? null : error.getCause());
            }
        } catch (RuntimeException ignored) { }
    }

    private static JSONObject stringField(String value) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("stringValue", value == null ? "" : value);
        return obj;
    }

    private static JSONObject intField(long value) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("integerValue", String.valueOf(value));
        return obj;
    }

    public static String mapFirestoreError(VolleyError error) {
        if (error == null) return "Lỗi đồng bộ đám mây.";
        if (error.networkResponse == null) {
            try {
                Log.e(TAG, "Firestore sync failed: " + error, error.getCause());
            } catch (RuntimeException ignored) { }
            if (error instanceof TimeoutError) {
                return "Đồng bộ đám mây quá lâu (timeout). Hãy thử lại.";
            }
            if (FirebaseAuthVolleyClient.hasCause(error, SSLException.class)) {
                return "Lỗi chứng chỉ SSL — kiểm tra lại Ngày & Giờ trên thiết bị.";
            }
            if (FirebaseAuthVolleyClient.hasCause(error, UnknownHostException.class)) {
                return "Không có kết nối mạng (không phân giải được máy chủ Firestore).";
            }
            if (error instanceof NoConnectionError) {
                return "Không có kết nối mạng để đồng bộ đám mây.";
            }
            Throwable cause = error.getCause();
            String detail = cause != null && cause.getMessage() != null
                    ? cause.getMessage() : error.getClass().getSimpleName();
            return "Lỗi kết nối Firestore (" + detail + ").";
        }
        int status = error.networkResponse.statusCode;
        if (status == 401 || status == 403) {
            return "Không có quyền truy cập Firestore (kiểm tra lại Rules hoặc đăng nhập lại).";
        }
        if (status == 404) {
            return "Chưa bật Cloud Firestore trên project Firebase.";
        }
        return "Lỗi đồng bộ đám mây (HTTP " + status + ").";
    }

    private void notifyMain(SyncCallback callback, boolean success, String message) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onComplete(success, message));
    }
}
