package com.laoban.identity.infrastructure.persistence;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.laoban.identity.domain.*;
import com.laoban.identity.application.port.out.*;
import static com.laoban.identity.infrastructure.persistence.JdbcTimes.ts;
@Repository
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class JdbcSessionRepository implements SessionRepository {
    private final JdbcTemplate jdbc;
    public JdbcSessionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public void create(UUID session, UUID user, Instant now, Instant accessExpiry, UUID access, Instant refreshExpiry) {
        jdbc.update("INSERT INTO identity_sessions(id,user_id,created_at,access_expires_at,access_token_id,refresh_expires_at) VALUES (?,?,?,?,?,?)",session,user,ts(now),ts(accessExpiry),access,ts(refreshExpiry));
    }
    @Override public void insertRefresh(String hash, UUID session, Instant now) {
        jdbc.update("INSERT INTO identity_refresh_tokens(token_hash,session_id,created_at) VALUES (?,?,?)",hash,session,ts(now));
    }
    @Override public Optional<RefreshRef> findRefresh(String hash) {
        return jdbc.query("SELECT s.user_id,s.id FROM identity_refresh_tokens r JOIN identity_sessions s ON s.id=r.session_id WHERE r.token_hash=?",
            (r,i)->new RefreshRef(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),hash).stream().findFirst();
    }
    @Override public Optional<RefreshSession> lockSession(UUID session) {
        return jdbc.query("SELECT refresh_expires_at,revoked_at FROM identity_sessions WHERE id=? FOR UPDATE",
            (r,i)->new RefreshSession(r.getTimestamp(1)==null?null:r.getTimestamp(1).toInstant(),r.getTimestamp(2)!=null),session).stream().findFirst();
    }
    @Override public boolean consumeRefresh(String hash, Instant now) {
        return jdbc.update("UPDATE identity_refresh_tokens SET consumed_at=? WHERE token_hash=? AND consumed_at IS NULL",ts(now),hash)==1;
    }
    @Override public void rotate(UUID session, UUID access, Instant expiry) {
        jdbc.update("UPDATE identity_sessions SET access_token_id=?,access_expires_at=? WHERE id=?",access,ts(expiry),session);
    }
    @Override public boolean lockActive(UUID user, UUID session) {
        return !jdbc.query("SELECT id FROM identity_sessions WHERE id=? AND user_id=? AND revoked_at IS NULL AND access_expires_at>now() FOR UPDATE",(r,i)->r.getObject(1,UUID.class),session,user).isEmpty();
    }
    @Override public boolean validAccess(UUID user, UUID session, UUID access, String role) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM identity_sessions s JOIN identity_users u ON u.id=s.user_id
            WHERE s.id=? AND s.user_id=? AND s.access_token_id=? AND s.revoked_at IS NULL AND s.access_expires_at>now()
            AND u.status='ACTIVE' AND u.role=?)
            """,Boolean.class,session,user,access,role));
    }
    @Override public void revoke(UUID user, UUID session) {
        jdbc.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=? AND user_id=? AND revoked_at IS NULL",session,user);
    }
    @Override public void revokeAll(UUID user, Instant now) {
        jdbc.update("UPDATE identity_sessions SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL",ts(now),user);
    }
}
