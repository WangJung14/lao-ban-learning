package com.laoban.identity.infrastructure.persistence;

import com.laoban.identity.application.port.out.PendingRegistrationRepository;
import com.laoban.identity.domain.PendingRegistration;
import com.laoban.identity.domain.RegistrationProfile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.UUID;
import static com.laoban.identity.infrastructure.persistence.JdbcTimes.ts;

@Repository
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
public class JdbcPendingRegistrationRepository implements PendingRegistrationRepository {
    private final JdbcTemplate jdbc;

    public JdbcPendingRegistrationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UUID userId, PendingRegistration draft) {
        jdbc.update("""
            INSERT INTO identity_pending_registrations(user_id,username,full_name,password_hash,token_hash,expires_at)
            VALUES (?,?,?,?,?,?)
            ON CONFLICT(user_id) DO UPDATE SET username=excluded.username, full_name=excluded.full_name,
            password_hash=excluded.password_hash, token_hash=excluded.token_hash, expires_at=excluded.expires_at
            """, userId, draft.profile().username(), draft.profile().fullName(), draft.passwordHash(),
            draft.tokenHash(), ts(draft.expiresAt()));
    }

    @Override
    public Optional<PendingRegistration> find(UUID userId) {
        return jdbc.query("""
            SELECT username,full_name,password_hash,token_hash,expires_at
            FROM identity_pending_registrations WHERE user_id=?
            """, (r,i) -> new PendingRegistration(new RegistrationProfile(r.getString(1), r.getString(2)),
            r.getString(3), r.getString(4), r.getTimestamp(5).toInstant()), userId).stream().findFirst();
    }

    @Override
    public void delete(UUID userId) {
        jdbc.update("DELETE FROM identity_pending_registrations WHERE user_id=?", userId);
    }
}
