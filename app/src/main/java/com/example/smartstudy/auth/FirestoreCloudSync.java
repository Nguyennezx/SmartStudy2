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
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;

/**
 * Syncs the complete SmartStudy SQLite snapshot per user (users/{uid}/sync/backup)
 * directly to Cloud Firestore REST API using Volley + Firebase Auth Bearer idToken.
 */
public final class FirestoreCloudSync {
    private static final String PREFS_NAME = "smartstudy_cloud_sync";
    private static final String KEY_LAST_UID = "last_synced_uid";
    private static final String KEY_LAST_SYNC_MS = "last_synced_at_ms";
    private static final long QUIET_UPLOAD_MIN_INTERVAL_MS = 60_000L;

    private static RequestQueue sharedQueue;
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor();
    private static long lastQuietUploadMs;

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

    private void recordSynced(String uid) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_UID, uid)
                .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
                .apply();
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

    /** Uploads current local SQLite snapshot to Firestore for the signed-in user. */
    public void uploadNow(AuthSession.User user, SyncCallback callback) {
        if (user == null || user.uid.isEmpty() || !isConfigured()) {
            notifyMain(callback, false, "Chưa đăng nhập hoặc chưa cấu hình Firestore.");
            return;
        }
        withValidToken(user, new FirebaseAuthVolleyClient.AuthCallback() {
            @Override
            public void onSuccess(AuthSession.User validUser) {
                performUpload(validUser, callback);
            }

            @Override
            public void onError(String message) {
                notifyMain(callback, false, message);
            }
        });
    }

    /** Best-effort rate-limited background upload (e.g., after BLE posture checkpoint). */
    public void uploadQuietlyIfSignedIn(boolean force) {
        AuthSession.User user = AuthSession.getCurrentUser(context);
        if (user == null || user.uid.isEmpty() || !isConfigured()) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastQuietUploadMs < QUIET_UPLOAD_MIN_INTERVAL_MS) return;
        lastQuietUploadMs = now;
        uploadNow(user, null);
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
                        recordSynced(user.uid);
                        notifyMain(callback, true, "Đã tải dữ liệu tài khoản từ đám mây.");
                    } catch (Exception e) {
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
                            performUpload(user, callback);
                        });
                    } else {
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

    private void performUpload(AuthSession.User user, SyncCallback callback) {
        IO_EXECUTOR.execute(() -> {
            JSONObject body;
            try {
                LocalDataSnapshot.ExportResult exported = LocalDataSnapshot.exportAll(context);
                JSONObject fields = new JSONObject();
                fields.put("version", intField(1));
                fields.put("updatedAtMs", intField(System.currentTimeMillis()));
                fields.put("email", stringField(user.email));
                fields.put("displayName", stringField(user.effectiveName()));
                fields.put("subjectCount", intField(exported.subjectCount));
                fields.put("scheduleCount", intField(exported.scheduleCount));
                fields.put("examCount", intField(exported.examCount));
                fields.put("postureSessionCount", intField(exported.postureSessionCount));
                fields.put("payloadJson", stringField(exported.payloadJson));
                body = new JSONObject();
                body.put("fields", fields);
            } catch (Exception e) {
                notifyMain(callback, false, "Không thể đóng gói dữ liệu cục bộ.");
                return;
            }

            // Use POST + X-HTTP-Method-Override: PATCH for universal compatibility across all Android HttpURLConnection stacks.
            String url = documentUrl(projectId, user.uid);
            JsonObjectRequest request = new JsonObjectRequest(
                    Request.Method.POST, url, body,
                    response -> {
                        recordSynced(user.uid);
                        notifyMain(callback, true, "Đã đồng bộ dữ liệu lên Cloud Firestore.");
                    },
                    error -> notifyMain(callback, false, mapFirestoreError(error))) {
                @Override
                public Map<String, String> getHeaders() {
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Authorization", "Bearer " + user.idToken);
                    headers.put("X-HTTP-Method-Override", "PATCH");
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
                Log.e("SmartStudySync", "Firestore sync failed: " + error, error.getCause());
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
