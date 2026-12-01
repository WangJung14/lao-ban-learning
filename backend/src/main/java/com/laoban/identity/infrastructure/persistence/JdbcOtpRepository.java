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
public class JdbcOtpRepository implements OtpRepository {
    private final JdbcTemplate jdbc;
    public JdbcOtpRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String LIVE = " AND consumed_at IS NULL AND invalidated_at IS NULL";
    @Override public long countSince(UUID user, OtpPurpose purpose, Instant since) {
        return jdbc.queryForObject("SELECT count(*) FROM identity_otp_challenges WHERE user_id=? AND purpose=? AND created_at>?", Long.class, user, purpose.name(), ts(since));
    }
    @Override public void invalidate(UUID user, OtpPurpose purpose, Instant now) {
        jdbc.update("UPDATE identity_otp_challenges SET invalidated_at=? WHERE user_id=? AND purpose=?" + LIVE, ts(now), user, purpose.name());
    }
    @Override public void invalidateAll(UUID user, Instant now) {
        jdbc.update("UPDATE identity_otp_challenges SET invalidated_at=? WHERE user_id=?" + LIVE, ts(now), user);
    }
    @Override public void insert(UUID id, UUID user, OtpPurpose purpose, String hash, Instant now, Instant expiry, UUID session) {
        jdbc.update("INSERT INTO identity_otp_challenges(id,user_id,purpose,otp_hash,created_at,expires_at,session_id) VALUES (?,?,?,?,?,?,?)", id, user, purpose.name(), hash, ts(now), ts(expiry), session);
    }
    @Override public Optional<OtpChallenge> lockLive(UUID user, OtpPurpose purpose) {
        return jdbc.query("SELECT id,otp_hash,expires_at,failed_attempts,session_id FROM identity_otp_challenges WHERE user_id=? AND purpose=?" + LIVE + " FOR UPDATE",
            (r,i) -> new OtpChallenge(r.getObject(1,UUID.class),r.getString(2),r.getTimestamp(3).toInstant(),r.getInt(4),r.getObject(5,UUID.class)),user,purpose.name()).stream().findFirst();
    }
    @Override public void fail(UUID id) { jdbc.update("UPDATE identity_otp_challenges SET failed_attempts=failed_attempts+1 WHERE id=?",id); }
    @Override public void consume(UUID id, Instant now) { jdbc.update("UPDATE identity_otp_challenges SET consumed_at=? WHERE id=?",ts(now),id); }
}
