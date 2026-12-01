package com.laoban.identity.infrastructure.security;

import com.laoban.identity.application.port.out.SessionRepository;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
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
    @Bean JwtDecoder identityDecoder(SessionRepository sessions){
        NimbusJwtDecoder decoder=NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return token->{
            Jwt jwt=decoder.decode(token);
            UUID user,session,access;
            try{user=UUID.fromString(jwt.getSubject());session=UUID.fromString(jwt.getClaimAsString("sid"));access=UUID.fromString(jwt.getId());}
            catch(IllegalArgumentException | NullPointerException ex){throw new BadJwtException("Invalid session");}
            boolean valid = sessions.validAccess(user, session, access, jwt.getClaimAsString("role"));
            if(!valid)throw new BadJwtException("Invalid session");
            return jwt;
        };
    }
}

