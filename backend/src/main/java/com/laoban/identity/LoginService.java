package com.laoban.identity;

import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.laoban.identity.RegistrationService.ts;

@Service
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class LoginService {
    private final JdbcTemplate jdbc;
    private final RegistrationService limits;
    private final JwtEncoder encoder;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(12);
    private final String dummy=passwords.encode(UUID.randomUUID().toString());
    public LoginService(JdbcTemplate jdbc,RegistrationService limits,JwtEncoder encoder){
        this.jdbc=jdbc;this.limits=limits;this.encoder=encoder;
    }
    record Account(UUID id,String email,String hash,String role,String status){}
    public record Tokens(String accessToken,String tokenType,long expiresIn){}
    public record Me(UUID id,String email,String role){}
    @Transactional
    public Optional<Tokens> login(String rawEmail,String password,String ip){
        String email=IdentityCrypto.email(rawEmail);
        Instant now=Instant.now();
        if(!limits.quota("login-ip",ip,100,now) || !limits.quota("login-email",email,10,now))return Optional.empty();
        if(!IdentityCrypto.validPassword(password))return Optional.empty();
        List<Account> rows=jdbc.query("SELECT id,email,password_hash,role,status FROM identity_users WHERE email=? FOR UPDATE",(r,i)->new Account(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5)),email);
        Account user=rows.isEmpty()?null:rows.getFirst();
        boolean matches=passwords.matches(password,user==null || user.hash()==null?dummy:user.hash());
        if(user==null || !matches || !"ACTIVE".equals(user.status()))return Optional.empty();
        UUID session=UUID.randomUUID();
        Instant expiry=now.plusSeconds(900);
        jdbc.update("INSERT INTO identity_sessions(id,user_id,created_at,access_expires_at) VALUES (?,?,?,?)",session,user.id(),ts(now),ts(expiry));
        return Optional.of(new Tokens(token(user.id(),user.role(),session,now,expiry),"Bearer",900));
    }
    private String token(UUID user,String role,UUID session,Instant now,Instant expiry){
        JwtClaimsSet claims=JwtClaimsSet.builder().issuer(IdentityJwtConfiguration.ISSUER).subject(user.toString())
            .id(session.toString()).issuedAt(now).expiresAt(expiry).claim("role",role).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
    }
    @Transactional(readOnly=true)
    public Optional<Me> me(UUID user){
        return jdbc.query("SELECT id,email,role FROM identity_users WHERE id=? AND status='ACTIVE'",(r,i)->new Me(r.getObject(1,UUID.class),r.getString(2),r.getString(3)),user).stream().findFirst();
    }
    @Transactional
    public void logout(UUID user,UUID session){
        jdbc.update("UPDATE identity_sessions SET revoked_at=now() WHERE id=? AND user_id=? AND revoked_at IS NULL",session,user);
    }
}
