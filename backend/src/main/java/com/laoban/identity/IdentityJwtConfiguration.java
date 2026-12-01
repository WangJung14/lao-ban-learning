package com.laoban.identity;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

@io.swagger.v3.oas.annotations.security.SecurityScheme(name="bearerAuth",type=io.swagger.v3.oas.annotations.enums.SecuritySchemeType.HTTP,scheme="bearer",bearerFormat="JWT")
@Configuration
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class IdentityJwtConfiguration {
    public static final String ISSUER="laoban-local";
    private final SecretKeySpec key;
    public IdentityJwtConfiguration(@Value("${identity.jwt-secret}") String secret,@Value("${identity.otp-secret}") String otpSecret){
        byte[] bytes=secret.getBytes(StandardCharsets.UTF_8);
        if(bytes.length<32 || secret.equals(otpSecret))throw new IllegalArgumentException("IDENTITY_JWT_SECRET must be independent and at least 32 bytes");
        key=new SecretKeySpec(bytes,"HmacSHA256");
    }
    @Bean JwtEncoder identityEncoder(){return new NimbusJwtEncoder(new ImmutableSecret<>(key));}
    @Bean JwtDecoder identityDecoder(JdbcTemplate jdbc){
        NimbusJwtDecoder decoder=NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return token->{
            Jwt jwt=decoder.decode(token);
            UUID user,session,access;
            try{user=UUID.fromString(jwt.getSubject());session=UUID.fromString(jwt.getClaimAsString("sid"));access=UUID.fromString(jwt.getId());}
            catch(IllegalArgumentException | NullPointerException ex){throw new BadJwtException("Invalid session");}
            Boolean valid=jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM identity_sessions s JOIN identity_users u ON u.id=s.user_id
                WHERE s.id=? AND s.user_id=? AND s.access_token_id=? AND s.revoked_at IS NULL AND s.access_expires_at>now()
                AND u.status='ACTIVE' AND u.role=?)
                """,Boolean.class,session,user,access,jwt.getClaimAsString("role"));
            if(!Boolean.TRUE.equals(valid))throw new BadJwtException("Invalid session");
            return jwt;
        };
    }
}
