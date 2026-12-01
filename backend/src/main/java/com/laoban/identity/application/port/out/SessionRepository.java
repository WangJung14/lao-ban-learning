package com.laoban.identity.application.port.out;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import com.laoban.identity.domain.RefreshSession;
public interface SessionRepository {
    record RefreshRef(UUID user, UUID session) {}
    void create(UUID session, UUID user, Instant now, Instant accessExpiry, UUID access, Instant refreshExpiry);
    void insertRefresh(String hash, UUID session, Instant now);
    Optional<RefreshRef> findRefresh(String hash);
    Optional<RefreshSession> lockSession(UUID session);
    boolean consumeRefresh(String hash, Instant now);
    void rotate(UUID session, UUID access, Instant expiry);
    boolean lockActive(UUID user, UUID session);
    boolean validAccess(UUID user, UUID session, UUID access, String role);
    void revoke(UUID user, UUID session);
    void revokeAll(UUID user, Instant now);
}
