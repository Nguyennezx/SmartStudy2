package com.example.smartstudy.auth;

import java.util.regex.Pattern;

/** Pure-Java input validator for login, registration, and password reset forms. */
public final class AuthValidator {
    public static final int MIN_PASSWORD_LENGTH = 6;
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    public enum Error {
        NONE,
        EMPTY_NAME,
        EMPTY_EMAIL,
        INVALID_EMAIL,
        EMPTY_PASSWORD,
        PASSWORD_TOO_SHORT,
        PASSWORD_MISMATCH
    }

    private AuthValidator() { }

    // Kiểm tra email có rỗng hoặc sai định dạng Regex hay không.
    public static Error validateEmail(String email) {
        String trimmed = email == null ? "" : email.trim();
        if (trimmed.isEmpty()) return Error.EMPTY_EMAIL;
        if (!EMAIL_PATTERN.matcher(trimmed).matches()) return Error.INVALID_EMAIL;
        return Error.NONE;
    }

    // Kiểm tra dữ liệu form Đăng nhập: email hợp lệ và mật khẩu >= 6 ký tự.
    public static Error validateLogin(String email, String password) {
        Error emailError = validateEmail(email);
        if (emailError != Error.NONE) return emailError;
        if (password == null || password.isEmpty()) return Error.EMPTY_PASSWORD;
        if (password.length() < MIN_PASSWORD_LENGTH) return Error.PASSWORD_TOO_SHORT;
        return Error.NONE;
    }

    // Kiểm tra dữ liệu form Đăng ký: đủ họ tên, email/mật khẩu hợp lệ và mật khẩu nhập lại khớp.
    public static Error validateRegister(String displayName, String email,
                                         String password, String confirmPassword) {
        if (displayName == null || displayName.trim().isEmpty()) return Error.EMPTY_NAME;
        Error loginError = validateLogin(email, password);
        if (loginError != Error.NONE) return loginError;
        if (confirmPassword == null || !password.equals(confirmPassword)) {
            return Error.PASSWORD_MISMATCH;
        }
        return Error.NONE;
    }
}
