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

import org.json.JSONArray;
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
 * Uses official POST documents:commit for writes (100% compatible with Volley HurlStack)
 * and deterministic content hashing so local edits auto-save reliably.
 */
public final class FirestoreCloudSync {
    private static final String TAG = "SmartStudySync";
    private static final String PREFS_NAME = "smartstudy_cloud_sync";
    private static final String KEY_LAST_UID = "last_synced_uid";
    private static final String KEY_LAST_SYNC_MS = "last_synced_at_ms";
    private static final String KEY_LAST_HASH = "last_synced_hash";
    private static final String KEY_LAST_ERROR = "last_sync_error";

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

    // Tạo đường dẫn tài nguyên chuẩn Firestore cho bản sao lưu riêng của từng user (users/{uid}/sync/backup).
    public static String documentResourceName(String projectId, String uid) {
        return "projects/"
                + projectId
                + "/databases/(default)/documents/users/"
                + uid
                + "/sync/backup";
    }

    // Tạo URL đầy đủ để gọi GET đọc bản sao lưu từ Firestore REST API.
    public static String documentUrl(String projectId, String uid) {
        return "https://firestore.googleapis.com/v1/" + documentResourceName(projectId, uid);
    }

    // Tạo URL endpoint chính thức documents:commit để ghi dữ liệu lên Firestore bằng HTTP POST.
    public static String commitUrl(String projectId) {
        return "https://firestore.googleapis.com/v1/projects/"
                + projectId
                + "/databases/(default)/documents:commit";
    }

    // Lấy mốc thời gian đồng bộ thành công gần nhất (ms).
    public static long getLastSyncedAtMs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_SYNC_MS, 0L);
    }

    // Lấy UID của tài khoản đã đồng bộ thành công gần nhất trên máy này.
    public static String getLastSyncedUid(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_UID, "");
    }

    // Lấy thông báo lỗi đồng bộ gần nhất (rỗng nếu lần gần nhất thành công).
    public static String getLastSyncError(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_ERROR, "");
    }

    // Lấy mã băm SHA-256 của dữ liệu đã đồng bộ thành công gần nhất.
    static String getLastSyncedHash(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_HASH, "");
    }

    // Lưu lại uid, thời gian và mã băm SHA-256 sau khi đồng bộ Cloud thành công.
    private void recordSynced(String uid, String contentHash) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_UID, uid == null ? "" : uid)
                .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
                .putString(KEY_LAST_HASH, contentHash == null ? "" : contentHash)
                .putString(KEY_LAST_ERROR, "")
                .apply();
    }

    // Lưu lại thông báo lỗi nếu quá trình đồng bộ gặp sự cố.
    private void recordSyncError(String message) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_ERROR, message == null ? "" : message)
                .apply();
    }

    // So sánh uid và mã băm SHA-256 để quyết định có cần tải dữ liệu mới lên Cloud hay bỏ qua.
    static boolean shouldUploadForHash(String currentUid, String lastUid,
                                       String currentHash, String lastHash) {
        if (currentUid == null || currentUid.isEmpty()) return false;
        if (currentHash == null || currentHash.isEmpty()) return true;
        if (!currentUid.equals(lastUid)) return true;
        return !currentHash.equals(lastHash);
    }

    // Kiểm tra app đã có đủ FIREBASE_PROJECT_ID và FIREBASE_WEB_API_KEY hay chưa.
    public boolean isConfigured() {
        return !projectId.isEmpty() && authClient.hasApiKey();
    }

    // Chạy ngay sau khi đăng nhập: tải dữ liệu từ Firestore về máy; nếu tài khoản mới (404) thì đẩy dữ liệu ban đầu lên.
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
                recordSyncError(message);
                notifyMain(callback, false, message);
            }
        });
    }

    // Đẩy ngay toàn bộ dữ liệu cục bộ lên Cloud Firestore (dùng trước khi đăng xuất hoặc khi lưu hồ sơ).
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
                recordSyncError(message);
                notifyMain(callback, false, message);
            }
        });
    }

    // Tự động đồng bộ ngầm: xuất dữ liệu trên luồng nền, so sánh SHA-256 và chỉ upload khi thực sự có thay đổi.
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
                String err = "Không thể đóng gói dữ liệu cục bộ.";
                recordSyncError(err);
                notifyMain(callback, false, err);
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
                    recordSyncError(message);
                    Log.w(TAG, "Auto-sync token refresh failed: " + message);
                    notifyMain(callback, false, message);
                }
            });
        });
    }

    // Gọi đồng bộ ngầm tiện lợi (force = true upload ngay, force = false chỉ upload khi có thay đổi).
    public void uploadQuietlyIfSignedIn(boolean force) {
        if (force) {
            AuthSession.User user = AuthSession.getCurrentUser(context);
            if (user == null || user.uid.isEmpty() || !isConfigured()) return;
            uploadNow(user, null);
        } else {
            syncIfDirty(null);
        }
    }

    // Gọi HTTP GET tải bản sao lưu của tài khoản từ Firestore rồi khôi phục vào SQLite cục bộ.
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
                        String err = "Không thể khôi phục dữ liệu đám mây.";
                        recordSyncError(err);
                        notifyMain(callback, false, err);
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
                        String mapped = mapFirestoreError(error);
                        recordSyncError(mapped);
                        notifyMain(callback, false, mapped);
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

    // Đóng gói snapshot thành JSON chuẩn Firestore và gửi lên bằng HTTP POST documents:commit.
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
                body = buildCommitBody(documentResourceName(projectId, user.uid), fields);
            } catch (Exception e) {
                Log.e(TAG, "Failed to pack snapshot JSON", e);
                String err = "Không thể đóng gói dữ liệu cục bộ.";
                recordSyncError(err);
                notifyMain(callback, false, err);
                return;
            }

            // Official Firestore REST API v1 documents:commit uses plain HTTP POST,
            // avoiding HttpURLConnection ProtocolException on PATCH across all Android devices.
            String url = commitUrl(projectId);
            final String syncedHash = exported.contentHash;
            JsonObjectRequest request = new JsonObjectRequest(
                    Request.Method.POST, url, body,
                    response -> {
                        recordSynced(user.uid, syncedHash);
                        notifyMain(callback, true, "Đã đồng bộ dữ liệu lên Cloud Firestore.");
                    },
                    error -> {
                        logHttpError("performUpload", error);
                        String mapped = mapFirestoreError(error);
                        recordSyncError(mapped);
                        notifyMain(callback, false, mapped);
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

    // Dựng thân JSON {"writes":[{"update":{"name":...,"fields":...}}]} đúng chuẩn Firestore documents:commit.
    static JSONObject buildCommitBody(String resourceName, JSONObject fields) throws JSONException {
        JSONObject document = new JSONObject();
        document.put("name", resourceName);
        document.put("fields", fields);

        JSONObject write = new JSONObject();
        write.put("update", document);

        JSONArray writes = new JSONArray();
        writes.put(write);

        JSONObject root = new JSONObject();
        root.put("writes", writes);
        return root;
    }

    // Đảm bảo idToken còn hạn dùng; nếu sắp hết hạn (< 60s) thì tự động gọi refreshIdToken làm mới trước.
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

    // Chuyển mã lỗi HTTP / lỗi mạng của Firestore thành thông báo tiếng Việt dễ hiểu.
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
            return "Không có quyền truy cập Firestore (HTTP " + status + " — kiểm tra lại Firestore Rules hoặc đăng nhập lại).";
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
