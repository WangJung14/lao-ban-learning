package com.laoban.identity.application.port.in;
import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.model.IdentityResults.*;
public interface LoginService {
    Optional<Tokens> login(String email, String password, String ip);
    Optional<Tokens> refresh(String refreshToken, String ip);
    Optional<Me> me(UUID user);
    void logout(UUID user, UUID session);
}
