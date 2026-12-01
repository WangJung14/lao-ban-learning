package com.laoban.identity.domain;

import java.time.Instant;

public record PendingRegistration(RegistrationProfile profile, String passwordHash, String tokenHash, Instant expiresAt) {
    public boolean isLive(Instant now) {
        return expiresAt.isAfter(now);
    }
}
