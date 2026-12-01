package com.laoban.identity.infrastructure.persistence;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import com.laoban.identity.application.port.in.UsernameUnavailableException;
import org.springframework.stereotype.Repository;
import com.laoban.identity.domain.*;
import com.laoban.identity.application.port.out.*;
import static com.laoban.identity.infrastructure.persistence.JdbcTimes.ts;
@Repository
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class JdbcUserRepository implements UserRepository {
    private final JdbcTemplate jdbc;
    public JdbcUserRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String SELECT = "SELECT id,email,password_hash,role,status,username,full_name FROM identity_users ";
    private static UserAccount map(java.sql.ResultSet r, int row) throws java.sql.SQLException {
        return new UserAccount(r.getObject(1, UUID.class), r.getString(2), r.getString(3), Role.valueOf(r.getString(4)), AccountStatus.valueOf(r.getString(5)), r.getString(6), r.getString(7));
    }
    @Override public void createPending(UUID id, String email) {
        jdbc.update("INSERT INTO identity_users(id,email,status) VALUES (?,?,'PENDING_VERIFICATION') ON CONFLICT(email) DO NOTHING", id, email);
    }
    @Override public Optional<UserAccount> lockByEmail(String email) {
        return jdbc.query(SELECT + "WHERE email=? FOR UPDATE", JdbcUserRepository::map, email).stream().findFirst();
    }
    @Override public Optional<UserAccount> lockById(UUID id) {
        return jdbc.query(SELECT + "WHERE id=? FOR UPDATE", JdbcUserRepository::map, id).stream().findFirst();
    }
    @Override public Optional<UserAccount> findActive(UUID id) {
        return jdbc.query(SELECT + "WHERE id=? AND status='ACTIVE'", JdbcUserRepository::map, id).stream().findFirst();
    }
    @Override
    public void activate(UUID id, RegistrationProfile profile, String hash, Instant now) {
        try {
            jdbc.update("""
                UPDATE identity_users SET username=?,full_name=?,password_hash=?,status='ACTIVE',
                email_verified_at=?,updated_at=? WHERE id=? AND status='PENDING_VERIFICATION'
                """, profile.username(), profile.fullName(), hash, ts(now), ts(now), id);
        } catch (DuplicateKeyException conflict) {
            // Let the application transaction roll back OTP consumption on username conflict.
            throw new UsernameUnavailableException();
        }
    }
    @Override public void changePassword(UUID id, String hash, Instant now) {
        jdbc.update("UPDATE identity_users SET password_hash=?,updated_at=? WHERE id=?", hash, ts(now), id);
    }
    @Override public void softDelete(UUID id, Instant now) {
        jdbc.update("UPDATE identity_users SET status='DELETED',deleted_at=?,updated_at=?,password_hash=NULL WHERE id=?", ts(now), ts(now), id);
    }
}

