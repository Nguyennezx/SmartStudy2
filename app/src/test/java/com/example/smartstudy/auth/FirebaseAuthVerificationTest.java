package com.example.smartstudy.auth;

import org.junit.Test;

import static org.junit.Assert.*;

public class FirebaseAuthVerificationTest {
    @Test
    public void parsesVerifiedFlagFromLookupPayload() {
        String verified = "{\"users\":[{\"localId\":\"u1\",\"email\":\"a@b.com\",\"emailVerified\":true}]}";
        String verifiedSpaced = "{ \"users\" : [ { \"emailVerified\" : true } ] }";
        String unverified = "{\"users\":[{\"localId\":\"u1\",\"email\":\"a@b.com\",\"emailVerified\":false}]}";
        String missingField = "{\"users\":[{\"localId\":\"u1\",\"email\":\"a@b.com\"}]}";

        assertTrue(FirebaseAuthVolleyClient.parseEmailVerifiedRaw(verified));
        assertTrue(FirebaseAuthVolleyClient.parseEmailVerifiedRaw(verifiedSpaced));
        assertFalse(FirebaseAuthVolleyClient.parseEmailVerifiedRaw(unverified));
        assertFalse(FirebaseAuthVolleyClient.parseEmailVerifiedRaw(missingField));
        assertFalse(FirebaseAuthVolleyClient.parseEmailVerifiedRaw(""));
        assertFalse(FirebaseAuthVolleyClient.parseEmailVerifiedRaw(null));
    }

    @Test
    public void mapsUserNotFoundErrorToVietnamese() {
        String msg = FirebaseAuthErrorMapper.toVietnameseMessage("USER_NOT_FOUND", false);
        assertTrue(msg.contains("Không tìm thấy tài khoản"));
    }
}
