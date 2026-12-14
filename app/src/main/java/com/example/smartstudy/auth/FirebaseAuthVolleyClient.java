package com.example.smartstudy.auth;

import android.content.Context;
import android.util.Log;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NoConnectionError;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.TimeoutError;
import com.android.volley.VolleyError;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import com.example.smartstudy.BuildConfig;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Map;
import javax.net.ssl.SSLException;

/**
 * Calls Firebase Authentication REST API directly via Volley (no Firebase SDK needed).
 */
public final class FirebaseAuthVolleyClient {
    private static final String IDENTITY_BASE = "https://identitytoolkit.googleapis.com/v1/accounts:";
    private static final String SECURE_TOKEN_URL = "https://securetoken.googleapis.com/v1/token?key=";
    private static RequestQueue sharedQueue;

    public interface AuthCallback {
        void onSuccess(AuthSession.User user);
        void onError(String message);
    }

    public interface SimpleCallback {
        void onSuccess();
        void onError(String message);
    }

    public interface VerificationCallback {
        void onResult(boolean emailVerified);
        void onError(String message);
    }

    private static final String LOCALE_VI = "vi";

    private final RequestQueue queue;
    private final String apiKey;

    public FirebaseAuthVolleyClient(Context context) {
        this.queue = getQueue(context);
        this.apiKey = BuildConfig.FIREBASE_WEB_API_KEY == null
                ? "" : BuildConfig.FIREBASE_WEB_API_KEY.trim();
    }

    // Lấy RequestQueue dùng chung (Singleton) cho toàn bộ các yêu cầu mạng Volley.
    private static synchronized RequestQueue getQueue(Context context) {
        if (sharedQueue == null) {
            sharedQueue = Volley.newRequestQueue(context.getApplicationContext());
        }
        return sharedQueue;
    }

    // Kiểm tra đã cấu hình FIREBASE_WEB_API_KEY trong local.properties hay chưa.
    public boolean hasApiKey() {
        return !apiKey.isEmpty();
    }

    // Gọi API Firebase đăng nhập bằng Email và Mật khẩu (accounts:signInWithPassword).
    public void signIn(String email, String password, boolean rememberMe, AuthCallback callback) {
        if (!ensureApiKey(callback)) return;
        JSONObject body = new JSONObject();
        try {
            body.put("email", email.trim());
            body.put("password", password);
            body.put("returnSecureToken", true);
        } catch (JSONException ignored) { }

        String url = IDENTITY_BASE + "signInWithPassword?key=" + apiKey;
        enqueueJsonPost(url, body,
                response -> callback.onSuccess(parseUser(response, email.trim(), "", rememberMe)),
                error -> callback.onError(mapVolleyError(error)));
    }

    // Gọi API Firebase đăng ký tài khoản mới (accounts:signUp), sau đó cập nhật tên hiển thị.
    public void signUp(String displayName, String email, String password,
                       boolean rememberMe, AuthCallback callback) {
        if (!ensureApiKey(callback)) return;
        final String cleanName = displayName.trim();
        final String cleanEmail = email.trim();
        JSONObject body = new JSONObject();
        try {
            body.put("email", cleanEmail);
            body.put("password", password);
            body.put("returnSecureToken", true);
        } catch (JSONException ignored) { }

        String url = IDENTITY_BASE + "signUp?key=" + apiKey;
        enqueueJsonPost(url, body, response -> {
            AuthSession.User created = parseUser(response, cleanEmail, cleanName, rememberMe);
            if (cleanName.isEmpty() || created.idToken.isEmpty()) {
                callback.onSuccess(created);
                return;
            }
            // Persist display name on Firebase profile right after registration.
            updateDisplayName(created, cleanName, new AuthCallback() {
                @Override public void onSuccess(AuthSession.User updated) {
                    callback.onSuccess(updated);
                }
                @Override public void onError(String ignored) {
                    // Registration already succeeded; keep the local displayName cleanly.
                    callback.onSuccess(created);
                }
            });
        }, error -> callback.onError(mapVolleyError(error)));
    }

    // Cập nhật tên hiển thị lên Firebase Auth (tự động làm mới idToken trước nếu sắp hết hạn).
    public void updateDisplayName(AuthSession.User current, String newName, AuthCallback callback) {
        if (!ensureApiKey(callback)) return;
        final String cleanName = newName.trim();
        Runnable performUpdate = () -> sendUpdateProfile(current, current.idToken, cleanName, callback);
        if (System.currentTimeMillis() + 60_000L >= current.expiresAtMs && !current.refreshToken.isEmpty()) {
            refreshIdToken(current, new AuthCallback() {
                @Override public void onSuccess(AuthSession.User refreshed) {
                    sendUpdateProfile(refreshed, refreshed.idToken, cleanName, callback);
                }
                @Override public void onError(String message) {
                    callback.onError(message);
                }
            });
        } else {
            performUpdate.run();
        }
    }

    // Gửi yêu cầu POST accounts:update kèm idToken để lưu displayName mới lên Firebase.
    private void sendUpdateProfile(AuthSession.User current, String idToken,
                                   String cleanName, AuthCallback callback) {
        JSONObject body = new JSONObject();
        try {
            body.put("idToken", idToken);
            body.put("displayName", cleanName);
            body.put("returnSecureToken", true);
        } catch (JSONException ignored) { }

        String url = IDENTITY_BASE + "update?key=" + apiKey;
        enqueueJsonPost(url, body, response -> {
            String nextToken = response.optString("idToken", idToken);
            String nextRefresh = response.optString("refreshToken", current.refreshToken);
            long expiresInSec = parseExpiresSeconds(response.optString("expiresIn", ""));
            long nextExpiry = expiresInSec > 0L
                    ? System.currentTimeMillis() + expiresInSec * 1000L
                    : current.expiresAtMs;
            String confirmedName = response.optString("displayName", cleanName);
            callback.onSuccess(new AuthSession.User(
                    current.uid, current.email, confirmedName,
                    nextToken, nextRefresh, nextExpiry, current.remembered));
        }, error -> callback.onError(mapVolleyError(error)));
    }

    // Gửi email đặt lại mật khẩu bằng tiếng Việt (accounts:sendOobCode, requestType = PASSWORD_RESET).
    public void sendPasswordReset(String email, SimpleCallback callback) {
        if (!hasApiKey()) {
            callback.onError(missingKeyMessage());
            return;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("requestType", "PASSWORD_RESET");
            body.put("email", email.trim());
        } catch (JSONException ignored) { }

        String url = IDENTITY_BASE + "sendOobCode?key=" + apiKey;
        enqueueJsonPost(url, body, vietnameseLocaleHeaders(),
                response -> callback.onSuccess(),
                error -> callback.onError(mapVolleyError(error)));
    }

    // Gửi email xác minh tài khoản bằng tiếng Việt (accounts:sendOobCode, requestType = VERIFY_EMAIL).
    public void sendEmailVerification(String idToken, SimpleCallback callback) {
        if (!hasApiKey()) {
            callback.onError(missingKeyMessage());
            return;
        }
        if (idToken == null || idToken.trim().isEmpty()) {
            callback.onError("Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại.");
            return;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("requestType", "VERIFY_EMAIL");
            body.put("idToken", idToken.trim());
        } catch (JSONException ignored) { }

        String url = IDENTITY_BASE + "sendOobCode?key=" + apiKey;
        enqueueJsonPost(url, body, vietnameseLocaleHeaders(),
                response -> callback.onSuccess(),
                error -> callback.onError(mapVolleyError(error)));
    }

    // Hỏi trực tiếp server Firebase (accounts:lookup) xem người dùng đã bấm link xác minh email hay chưa.
    public void checkEmailVerified(String idToken, VerificationCallback callback) {
        if (!hasApiKey()) {
            callback.onError(missingKeyMessage());
            return;
        }
        if (idToken == null || idToken.trim().isEmpty()) {
            callback.onError("Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại.");
            return;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("idToken", idToken.trim());
        } catch (JSONException ignored) { }

        String url = IDENTITY_BASE + "lookup?key=" + apiKey;
        enqueueJsonPost(url, body, null,
                response -> callback.onResult(parseEmailVerified(response)),
                error -> callback.onError(mapVolleyError(error)));
    }

    // Đọc cờ emailVerified trong đối tượng JSON trả về từ API accounts:lookup.
    static boolean parseEmailVerified(JSONObject response) {
        if (response == null) return false;
        org.json.JSONArray users = response.optJSONArray("users");
        if (users != null && users.length() > 0) {
            JSONObject first = users.optJSONObject(0);
            if (first != null) {
                return first.optBoolean("emailVerified", false);
            }
        }
        return parseEmailVerifiedRaw(response.toString());
    }

    // Kiểm tra chuỗi JSON thô có chứa "emailVerified":true hay không (hỗ trợ chạy Unit Test JVM).
    static boolean parseEmailVerifiedRaw(String rawJson) {
        if (rawJson == null || rawJson.isEmpty()) return false;
        return rawJson.replaceAll("\\s+", "").contains("\"emailVerified\":true");
    }

    // Tạo header X-Firebase-Locale: vi để email và trang xác nhận Firebase hiển thị tiếng Việt.
    private static Map<String, String> vietnameseLocaleHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("X-Firebase-Locale", LOCALE_VI);
        return headers;
    }

    // Dùng refreshToken đổi lấy idToken mới (vì idToken của Firebase hết hạn sau 1 giờ).
    public void refreshIdToken(AuthSession.User current, AuthCallback callback) {
        if (!ensureApiKey(callback)) return;
        String url = SECURE_TOKEN_URL + apiKey;
        StringRequest request = new StringRequest(Request.Method.POST, url, raw -> {
            try {
                JSONObject json = new JSONObject(raw);
                String newToken = json.optString("id_token", current.idToken);
                String newRefresh = json.optString("refresh_token", current.refreshToken);
                long expiresSec = parseExpiresSeconds(json.optString("expires_in", "3600"));
                callback.onSuccess(new AuthSession.User(
                        current.uid, current.email, current.displayName,
                        newToken, newRefresh,
                        System.currentTimeMillis() + expiresSec * 1000L,
                        current.remembered));
            } catch (JSONException e) {
                callback.onError("Không thể làm mới phiên đăng nhập.");
            }
        }, error -> callback.onError(mapVolleyError(error))) {
            @Override
            protected Map<String, String> getParams() {
                Map<String, String> params = new HashMap<>();
                params.put("grant_type", "refresh_token");
                params.put("refresh_token", current.refreshToken);
                return params;
            }
        };
        request.setRetryPolicy(new DefaultRetryPolicy(15_000, 1, 1.0f));
        queue.add(request);
    }

    // Gửi yêu cầu HTTP POST dạng JSON qua Volley (không kèm header phụ).
    private void enqueueJsonPost(
            String url,
            JSONObject body,
            com.android.volley.Response.Listener<JSONObject> onSuccess,
            com.android.volley.Response.ErrorListener onError) {
        enqueueJsonPost(url, body, null, onSuccess, onError);
    }

    // Gửi yêu cầu HTTP POST dạng JSON qua Volley kèm header tùy chọn và timeout 15 giây.
    private void enqueueJsonPost(
            String url,
            JSONObject body,
            Map<String, String> extraHeaders,
            com.android.volley.Response.Listener<JSONObject> onSuccess,
            com.android.volley.Response.ErrorListener onError) {
        JsonObjectRequest request = new JsonObjectRequest(
                Request.Method.POST, url, body, onSuccess, onError) {
            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                if (extraHeaders != null) {
                    headers.putAll(extraHeaders);
                }
                return headers;
            }
        };
        request.setRetryPolicy(new DefaultRetryPolicy(15_000, 1, 1.0f));
        queue.add(request);
    }

    // Kiểm tra có API key trước khi gọi Firebase Auth; nếu thiếu thì báo lỗi ngay cho callback.
    private boolean ensureApiKey(AuthCallback callback) {
        if (!hasApiKey()) {
            callback.onError(missingKeyMessage());
            return false;
        }
        return true;
    }

    private static String missingKeyMessage() {
        return "Chưa cấu hình FIREBASE_WEB_API_KEY trong local.properties.";
    }

    // Chuyển JSON phản hồi đăng nhập/đăng ký thành đối tượng AuthSession.User.
    private static AuthSession.User parseUser(JSONObject response, String fallbackEmail,
                                              String fallbackName, boolean rememberMe) {
        String uid = response.optString("localId", "");
        String email = response.optString("email", fallbackEmail);
        String name = response.optString("displayName", fallbackName);
        if (name.trim().isEmpty()) name = fallbackName;
        String idToken = response.optString("idToken", "");
        String refreshToken = response.optString("refreshToken", "");
        long expiresInSec = parseExpiresSeconds(response.optString("expiresIn", "3600"));
        long expiresAtMs = System.currentTimeMillis() + expiresInSec * 1000L;
        return new AuthSession.User(uid, email, name, idToken, refreshToken, expiresAtMs, rememberMe);
    }

    // Chuyển số giây hết hạn token từ chuỗi sang kiểu long (mặc định 3600 giây).
    private static long parseExpiresSeconds(String value) {
        try {
            long parsed = Long.parseLong(value.trim());
            return parsed > 0L ? parsed : 3600L;
        } catch (RuntimeException ignored) {
            return 3600L;
        }
    }

    // Phân loại lỗi Volley (lỗi từ Firebase, timeout, SSL, DNS, mất mạng) thành thông báo tiếng Việt.
    static String mapVolleyError(VolleyError error) {
        if (error == null) return FirebaseAuthErrorMapper.toVietnameseMessage("", false);
        if (error.networkResponse != null) {
            String code = FirebaseAuthErrorMapper.extractCode(error.networkResponse.data);
            return FirebaseAuthErrorMapper.toVietnameseMessage(code, false);
        }
        Throwable cause = error.getCause();
        try {
            Log.e("SmartStudyAuth", "Volley auth request failed: " + error, cause);
        } catch (RuntimeException ignored) { }

        if (error instanceof TimeoutError) {
            return "Kết nối tới Firebase quá lâu (timeout). Hãy thử lại.";
        }
        if (hasCause(error, SSLException.class)) {
            return "Lỗi chứng chỉ bảo mật SSL — hãy kiểm tra lại Ngày & Giờ trên điện thoại/máy ảo có đúng hiện tại không.";
        }
        if (hasCause(error, UnknownHostException.class)) {
            return "Không truy cập được máy chủ Firebase (lỗi DNS/mạng — thử tắt bật Wi-Fi hoặc kiểm tra kết nối Internet của máy).";
        }
        if (error instanceof NoConnectionError) {
            String detail = cause != null && cause.getMessage() != null ? " (" + cause.getMessage() + ")" : "";
            return "Không thể kết nối tới Firebase" + detail;
        }
        String detail = cause != null && cause.getMessage() != null
                ? cause.getMessage() : error.getClass().getSimpleName();
        return "Lỗi kết nối (" + detail + ").";
    }

    // Duyệt chuỗi ngoại lệ gốc (getCause) để kiểm tra có chứa loại lỗi mạng cụ thể (SSL/DNS) hay không.
    static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable cursor = error;
        int depth = 0;
        while (cursor != null && depth < 8) {
            if (type.isInstance(cursor)) return true;
            cursor = cursor.getCause();
            depth++;
        }
        return false;
    }
}
