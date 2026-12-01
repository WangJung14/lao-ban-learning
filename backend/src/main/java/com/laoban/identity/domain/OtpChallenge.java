package com.laoban.identity.domain;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.util.Objects;
public record OtpChallenge(UUID id, String hash, Instant expiresAt, int failedAttempts, UUID sessionId) {
    public boolean canVerify(UUID session, Instant now) {
        return Objects.equals(sessionId, session) && expiresAt.isAfter(now) && failedAttempts < 5;
    }
}
