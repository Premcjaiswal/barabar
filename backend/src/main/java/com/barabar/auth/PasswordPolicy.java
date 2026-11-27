package com.barabar.auth;

import com.barabar.common.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * The password rules from docs/ARCHITECTURE.md section 6.1: 10 or more characters,
 * at most 72 bytes (the limit of BCrypt), and not one of the most common passwords.
 * Length is favoured over composition rules, in line with current NIST guidance.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_BYTES = 72;

    /** Long-enough passwords that still appear at the top of every leaked-password list. */
    private static final Set<String> COMMON = Set.of(
            "1234567890", "12345678910", "0123456789", "0987654321", "1234567891", "123456789a",
            "1q2w3e4r5t", "1qaz2wsx3edc", "q1w2e3r4t5", "qwertyuiop", "qwerty12345", "qwerty123456",
            "password12", "password123", "password1234", "passwordpassword", "iloveyou123", "iloveyou12",
            "abcdefghij", "abcd123456", "abc1234567", "a123456789", "aaaaaaaaaa", "1111111111",
            "0000000000", "9876543210", "letmein123", "welcome123", "admin12345", "football123",
            "india12345", "sachin12345", "barabar123", "barabar1234", "changeme123", "p@ssword123",
            "p@ssw0rd123", "passw0rd123", "zxcvbnm123", "asdfghjkl1");

    private PasswordPolicy() {
    }

    /** Throws a field-level validation error on {@code field} when the password is not acceptable. */
    public static void check(String password, String field) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw ApiException.invalidField(field, "Use at least " + MIN_LENGTH + " characters.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw ApiException.invalidField(field, "Use a shorter password (72 characters at most).");
        }
        if (COMMON.contains(password.toLowerCase(Locale.ROOT))) {
            throw ApiException.invalidField(field, "That password is too common. Choose something harder to guess.");
        }
    }
}
