package com.laoban.identity.domain;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.util.Objects;
public record ActionGrant(UUID userId, UUID sessionId, Instant expiresAt, boolean used) {
    public boolean canConsume(UUID session, Instant now) {
        return !used && expiresAt.isAfter(now) && Objects.equals(sessionId, session);
    }
}
