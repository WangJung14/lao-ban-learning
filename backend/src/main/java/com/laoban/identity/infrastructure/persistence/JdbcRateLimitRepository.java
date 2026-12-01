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
public class JdbcRateLimitRepository implements RateLimitRepository {
    private final JdbcTemplate jdbc;
    public JdbcRateLimitRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public boolean acquire(String scope, String subjectHash, Instant window, int limit) {
        return !jdbc.query("""
            INSERT INTO identity_rate_windows(scope,subject_hash,window_start,attempts) VALUES (?,?,?,1)
            ON CONFLICT(scope,subject_hash,window_start) DO UPDATE SET attempts=identity_rate_windows.attempts+1
            WHERE identity_rate_windows.attempts < ? RETURNING attempts
            """,(r,i)->r.getInt(1),scope,subjectHash,ts(window),limit).isEmpty();
    }
}
