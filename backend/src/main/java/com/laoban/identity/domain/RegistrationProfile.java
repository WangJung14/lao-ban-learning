package com.laoban.identity.domain;

import java.util.Locale;

public record RegistrationProfile(String username, String fullName) {
    public RegistrationProfile {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,32}")) {
            throw new IllegalArgumentException("Invalid username");
        }
        if (fullName == null || fullName.isBlank() || fullName.length() > 100 ||
            fullName.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid full name");
        }
        username = username.toLowerCase(Locale.ROOT);
        fullName = fullName.strip();
    }
}
