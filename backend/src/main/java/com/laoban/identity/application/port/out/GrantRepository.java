package com.laoban.identity.application.port.out;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import com.laoban.identity.domain.*;
public interface GrantRepository {
    void invalidate(UUID user, OtpPurpose purpose, Instant now);
    void invalidateAll(UUID user, Instant now);
    void insert(String hash, UUID user, OtpPurpose purpose, UUID session, Instant now, Instant expiry);
    Optional<UUID> findUser(String hash, OtpPurpose purpose);
    Optional<ActionGrant> lock(String hash, OtpPurpose purpose);
    void consume(String hash, Instant now);
}
