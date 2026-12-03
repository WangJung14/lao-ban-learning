package com.laoban.identity.infrastructure.security;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import com.laoban.identity.domain.Role;
import com.laoban.identity.application.port.out.AccessTokenIssuer;
import org.springframework.stereotype.Component;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
@Component
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class JwtAccessTokenIssuer implements AccessTokenIssuer {
    private final JwtEncoder encoder;
    public JwtAccessTokenIssuer(JwtEncoder encoder) { this.encoder = encoder; }
    @Override public String issue(UUID user, Role role, UUID session, UUID access, Instant now, Instant expiry) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(IdentityJwtConfiguration.ISSUER).subject(user.toString())
            .id(access.toString()).claim("sid",session.toString()).issuedAt(now).expiresAt(expiry).claim("role",role.name()).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
    }
}
