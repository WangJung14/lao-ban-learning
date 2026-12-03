package com.laoban.identity.application.port.in;
import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.model.IdentityResults.Verified;
public interface AccountDeletionService {
    boolean requestDeletion(UUID user, UUID session, String currentPassword, String ip);
    Optional<Verified> verifyDeletion(UUID user, UUID session, String otp, String ip);
    boolean confirmDeletion(UUID user, UUID session, String token, String ip);
}
