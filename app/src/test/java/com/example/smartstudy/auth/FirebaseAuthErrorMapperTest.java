package com.example.smartstudy.auth;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

public class FirebaseAuthErrorMapperTest {
    @Test public void extractsAndTranslatesFirebaseErrorCodes() {
        String body = "{\"error\":{\"code\":400,\"message\":\"WEAK_PASSWORD : Password should be at least 6 characters\"}}";
        String code = FirebaseAuthErrorMapper.extractCode(body.getBytes(StandardCharsets.UTF_8));
        assertEquals("WEAK_PASSWORD", code);
        assertTrue(FirebaseAuthErrorMapper.toVietnameseMessage(code, false).contains("6 ký tự"));

        assertTrue(FirebaseAuthErrorMapper.toVietnameseMessage("EMAIL_EXISTS", false).contains("đã được đăng ký"));
        assertTrue(FirebaseAuthErrorMapper.toVietnameseMessage("INVALID_LOGIN_CREDENTIALS", false).contains("không đúng"));
        assertTrue(FirebaseAuthErrorMapper.toVietnameseMessage("", true).contains("kết nối mạng"));
    }
}
