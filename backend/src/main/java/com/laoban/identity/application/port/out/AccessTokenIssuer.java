package com.laoban.identity.application.port.out;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import com.laoban.identity.domain.Role;
public interface AccessTokenIssuer {
    String issue(UUID user, Role role, UUID session, UUID access, Instant now, Instant expiry);
}
