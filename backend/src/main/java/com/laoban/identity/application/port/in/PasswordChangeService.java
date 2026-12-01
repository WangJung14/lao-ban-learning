package com.laoban.identity.application.port.in;
import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.model.IdentityResults.Verified;
public interface PasswordChangeService {
    boolean requestChange(UUID user, UUID session, String currentPassword, String ip);
    Optional<Verified> verifyChange(UUID user, UUID session, String otp, String ip);
    boolean confirmChange(UUID user, UUID session, String token, String newPassword, String ip);
}
