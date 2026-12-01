package com.laoban.identity.application.port.out;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import com.laoban.identity.domain.*;
public interface OtpRepository {
    long countSince(UUID user, OtpPurpose purpose, Instant since);
    void invalidate(UUID user, OtpPurpose purpose, Instant now);
    void invalidateAll(UUID user, Instant now);
    void insert(UUID id, UUID user, OtpPurpose purpose, String hash, Instant now, Instant expiry, UUID session);
    Optional<OtpChallenge> lockLive(UUID user, OtpPurpose purpose);
    void fail(UUID id);
    void consume(UUID id, Instant now);
}
