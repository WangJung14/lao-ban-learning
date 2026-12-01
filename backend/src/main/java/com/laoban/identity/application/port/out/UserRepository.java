package com.laoban.identity.application.port.out;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import com.laoban.identity.domain.UserAccount;
import com.laoban.identity.domain.RegistrationProfile;
public interface UserRepository {
    void createPending(UUID id, String email);
    Optional<UserAccount> lockByEmail(String email);
    Optional<UserAccount> lockById(UUID id);
    Optional<UserAccount> findActive(UUID id);
    void activate(UUID id, RegistrationProfile profile, String passwordHash, Instant now);
    void changePassword(UUID id, String passwordHash, Instant now);
    void softDelete(UUID id, Instant now);
}

