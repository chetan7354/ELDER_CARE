package com.carecircle.api.identity;

import com.carecircle.api.common.ApiException;
import java.util.Locale;
import java.util.Set;

public final class PasswordPolicy {
    private PasswordPolicy() {}

    private static final Set<String> COMMON = Set.of(
            "password123", "1234567890", "qwertyuiop", "password@123", "iloveyou12",
            "welcome@123", "india@1234", "admin@1234", "abcd@12345", "0123456789");

    public static void check(String password, String... personalValues) {
        if (password == null || password.length() < 10) {
            throw ApiException.badRequest("WEAK_PASSWORD", "Password must be at least 10 characters");
        }
        if (password.length() > 128) {
            throw ApiException.badRequest("WEAK_PASSWORD", "Password must be at most 128 characters");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower) || lower.chars().distinct().count() < 4) {
            throw ApiException.badRequest("WEAK_PASSWORD", "Password is too common");
        }
        for (String v : personalValues) {
            if (v != null && v.length() >= 4 && lower.contains(v.toLowerCase(Locale.ROOT))) {
                throw ApiException.badRequest("WEAK_PASSWORD", "Password must not contain your name or email");
            }
        }
    }
}
