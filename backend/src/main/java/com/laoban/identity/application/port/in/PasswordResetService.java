package com.laoban.identity.application.port.in;
import java.util.Optional;
import com.laoban.identity.application.model.IdentityResults.Verified;
public interface PasswordResetService {
    void requestReset(String email, String ip);
    Optional<Verified> verifyReset(String email, String otp, String ip);
    boolean confirmReset(String token, String newPassword, String ip);
}
