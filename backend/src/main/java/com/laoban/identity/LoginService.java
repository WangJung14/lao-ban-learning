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
    private final IdentityCrypto crypto;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(12);
    private final String dummy=passwords.encode(UUID.randomUUID().toString());
    public LoginService(JdbcTemplate jdbc,RegistrationService limits,JwtEncoder encoder,IdentityCrypto crypto){
        this.jdbc=jdbc;this.limits=limits;this.encoder=encoder;this.crypto=crypto;
    }
    record Account(UUID id,String email,String hash,String role,String status){}
    public record Tokens(String accessToken,String refreshToken,String tokenType,long expiresIn){}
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
        UUID session=UUID.randomUUID(), access=UUID.randomUUID();
        Instant expiry=now.plusSeconds(900);
        jdbc.update("INSERT INTO identity_sessions(id,user_id,created_at,access_expires_at,access_token_id,refresh_expires_at) VALUES (?,?,?,?,?,?)",session,user.id(),ts(now),ts(expiry),access,ts(now.plusSeconds(30L*86400)));
        return Optional.of(issue(user.id(),user.role(),session,access,now,expiry));
    }
    private Tokens issue(UUID user,String role,UUID session,UUID access,Instant now,Instant expiry){
        String refresh=crypto.opaqueToken();
        jdbc.update("INSERT INTO identity_refresh_tokens(token_hash,session_id,created_at) VALUES (?,?,?)",crypto.digest("refresh:"+refresh),session,ts(now));
        return new Tokens(token(user,role,session,access,now,expiry),refresh,"Bearer",java.time.Duration.between(now,expiry).toSeconds());
    }
    record RefreshRef(UUID user,UUID session){}
    record Session(String role,String status,Instant expiry,boolean revoked){}
    @Transactional
    public Optional<Tokens> refresh(String raw,String ip){
        Instant now=Instant.now();
        if(!limits.quota("refresh-ip",ip,120,now))return Optional.empty();
        String hash=crypto.digest("refresh:"+raw);
        var refs=jdbc.query("SELECT s.user_id,s.id FROM identity_refresh_tokens r JOIN identity_sessions s ON s.id=r.session_id WHERE r.token_hash=?",
            (r,i)->new RefreshRef(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),hash);
        if(refs.isEmpty())return Optional.empty();
        var ref=refs.getFirst();
        // Lock user then session; all account mutation flows must use the same lock order.
        var account=jdbc.queryForObject("SELECT role,status FROM identity_users WHERE id=? FOR UPDATE",(r,i)->new String[]{r.getString(1),r.getString(2)},ref.user());
        var current=jdbc.queryForObject("SELECT refresh_expires_at,revoked_at FROM identity_sessions WHERE id=? FOR UPDATE",
            (r,i)->new Session(account[0],account[1],r.getTimestamp(1)==null?null:r.getTimestamp(1).toInstant(),r.getTimestamp(2)!=null),ref.session());
        if(current.revoked() || !"ACTIVE".equals(current.status()) || current.expiry()==null || !current.expiry().isAfter(now))return Optional.empty();
        int consumed=jdbc.update("UPDATE identity_refresh_tokens SET consumed_at=? WHERE token_hash=? AND consumed_at IS NULL",ts(now),hash);
        if(consumed==0){
            // Replay of any previously used refresh token revokes the entire session family.
            logout(ref.user(),ref.session());return Optional.empty();
        }
        UUID access=UUID.randomUUID();
        Instant expiry=now.plusSeconds(900).isBefore(current.expiry())?now.plusSeconds(900):current.expiry();
        jdbc.update("UPDATE identity_sessions SET access_token_id=?,access_expires_at=? WHERE id=?",access,ts(expiry),ref.session());
        return Optional.of(issue(ref.user(),current.role(),ref.session(),access,now,expiry));
    }
    private String token(UUID user,String role,UUID session,UUID access,Instant now,Instant expiry){
        JwtClaimsSet claims=JwtClaimsSet.builder().issuer(IdentityJwtConfiguration.ISSUER).subject(user.toString())
            .id(access.toString()).claim("sid",session.toString()).issuedAt(now).expiresAt(expiry).claim("role",role).build();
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
