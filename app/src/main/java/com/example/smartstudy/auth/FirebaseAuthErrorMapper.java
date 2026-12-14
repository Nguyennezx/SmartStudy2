package com.example.smartstudy.auth;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Maps Firebase Auth REST API error codes into friendly Vietnamese messages. */
public final class FirebaseAuthErrorMapper {
    private static final Pattern ERROR_MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]+)\"");

    private FirebaseAuthErrorMapper() { }

    // Tách mã lỗi chính (ví dụ WEAK_PASSWORD, EMAIL_EXISTS) từ chuỗi JSON lỗi trả về của Firebase.
    public static String extractCode(byte[] responseBody) {
        if (responseBody == null || responseBody.length == 0) return "";
        String raw = new String(responseBody, StandardCharsets.UTF_8);
        Matcher matcher = ERROR_MESSAGE.matcher(raw);
        if (!matcher.find()) return "";
        String message = matcher.group(1);
        if (message == null) return "";
        int colon = message.indexOf(':');
        return (colon >= 0 ? message.substring(0, colon) : message).trim();
    }

    // Dịch mã lỗi Firebase Auth sang thông báo tiếng Việt thân thiện cho người dùng.
    public static String toVietnameseMessage(String errorCode, boolean networkUnavailable) {
        if (networkUnavailable) {
            return "Không có kết nối mạng. Kiểm tra Wi-Fi/4G rồi thử lại.";
        }
        if (errorCode == null) errorCode = "";
        switch (errorCode) {
            case "EMAIL_EXISTS":
                return "Email này đã được đăng ký tài khoản.";
            case "INVALID_LOGIN_CREDENTIALS":
            case "EMAIL_NOT_FOUND":
            case "INVALID_PASSWORD":
                return "Email hoặc mật khẩu không đúng.";
            case "INVALID_EMAIL":
                return "Địa chỉ email không hợp lệ.";
            case "WEAK_PASSWORD":
                return "Mật khẩu phải có ít nhất 6 ký tự.";
            case "USER_DISABLED":
                return "Tài khoản này đã bị vô hiệu hóa.";
            case "TOO_MANY_ATTEMPTS_TRY_LATER":
                return "Thử quá nhiều lần. Vui lòng đợi một lát rồi thử lại.";
            case "OPERATION_NOT_ALLOWED":
                return "Chưa bật đăng nhập Email/Mật khẩu trong Firebase Authentication.";
            case "API_KEY_INVALID":
                return "Web API Key Firebase không hợp lệ. Kiểm tra lại FIREBASE_WEB_API_KEY.";
            case "TOKEN_EXPIRED":
            case "INVALID_ID_TOKEN":
                return "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.";
            case "USER_NOT_FOUND":
                return "Không tìm thấy tài khoản. Vui lòng kiểm tra lại email hoặc đăng ký mới.";
            default:
                return errorCode.isEmpty()
                        ? "Không thể kết nối máy chủ xác thực. Thử lại sau."
                        : "Lỗi xác thực (" + errorCode + ").";
        }
    }
}
