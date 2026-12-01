package com.laoban.identity.domain;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
public final class IdentityPolicy {
    private IdentityPolicy() {}
    public static String normalizeEmail(String raw) { return raw.strip().toLowerCase(Locale.ROOT); }
    public static boolean validPassword(String password) {
        return password != null && password.length() >= 12 && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
