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
public class JdbcGrantRepository implements GrantRepository {
    private final JdbcTemplate jdbc;
    public JdbcGrantRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String LIVE = " AND consumed_at IS NULL AND invalidated_at IS NULL";
    @Override public void invalidate(UUID user, OtpPurpose purpose, Instant now) {
        jdbc.update("UPDATE identity_action_grants SET invalidated_at=? WHERE user_id=? AND purpose=?" + LIVE,ts(now),user,purpose.name());
    }
    @Override public void invalidateAll(UUID user, Instant now) {
        jdbc.update("UPDATE identity_action_grants SET invalidated_at=? WHERE user_id=?" + LIVE,ts(now),user);
    }
    @Override public void insert(String hash, UUID user, OtpPurpose purpose, UUID session, Instant now, Instant expiry) {
        jdbc.update("INSERT INTO identity_action_grants(token_hash,user_id,purpose,session_id,created_at,expires_at) VALUES (?,?,?,?,?,?)",hash,user,purpose.name(),session,ts(now),ts(expiry));
    }
    @Override public Optional<UUID> findUser(String hash, OtpPurpose purpose) {
        return jdbc.query("SELECT user_id FROM identity_action_grants WHERE token_hash=? AND purpose=?",(r,i)->r.getObject(1,UUID.class),hash,purpose.name()).stream().findFirst();
    }
    @Override public Optional<ActionGrant> lock(String hash, OtpPurpose purpose) {
        return jdbc.query("SELECT user_id,session_id,expires_at,consumed_at IS NOT NULL OR invalidated_at IS NOT NULL FROM identity_action_grants WHERE token_hash=? AND purpose=? FOR UPDATE",
            (r,i)->new ActionGrant(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getTimestamp(3).toInstant(),r.getBoolean(4)),hash,purpose.name()).stream().findFirst();
    }
    @Override public void consume(String hash, Instant now) { jdbc.update("UPDATE identity_action_grants SET consumed_at=? WHERE token_hash=?",ts(now),hash); }
}
