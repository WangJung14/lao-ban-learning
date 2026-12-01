package com.laoban.identity.domain;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
public record RefreshSession(Instant expiresAt, boolean revoked) {
    public boolean canRefresh(Instant now) { return !revoked && expiresAt != null && expiresAt.isAfter(now); }
    public Instant accessExpiry(Instant now) {
        Instant maximum = now.plusSeconds(900);
        return maximum.isBefore(expiresAt) ? maximum : expiresAt;
    }
}
