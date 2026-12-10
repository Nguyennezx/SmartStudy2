package com.example.smartstudy.auth;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AuthValidatorTest {
    @Test public void validatesLoginInputs() {
        assertEquals(AuthValidator.Error.EMPTY_EMAIL, AuthValidator.validateLogin("  ", "123456"));
        assertEquals(AuthValidator.Error.INVALID_EMAIL, AuthValidator.validateLogin("abc@invalid", "123456"));
        assertEquals(AuthValidator.Error.EMPTY_PASSWORD, AuthValidator.validateLogin("user@gmail.com", ""));
        assertEquals(AuthValidator.Error.PASSWORD_TOO_SHORT, AuthValidator.validateLogin("user@gmail.com", "12345"));
        assertEquals(AuthValidator.Error.NONE, AuthValidator.validateLogin("user@gmail.com", "123456"));
    }

    @Test public void validatesRegisterInputs() {
        assertEquals(AuthValidator.Error.EMPTY_NAME,
                AuthValidator.validateRegister(" ", "user@gmail.com", "123456", "123456"));
        assertEquals(AuthValidator.Error.PASSWORD_MISMATCH,
                AuthValidator.validateRegister("Minh", "user@gmail.com", "123456", "654321"));
        assertEquals(AuthValidator.Error.NONE,
                AuthValidator.validateRegister("Minh", "user@gmail.com", "123456", "123456"));
    }
}
