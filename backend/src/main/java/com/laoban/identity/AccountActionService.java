package com.laoban.identity;

import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.laoban.identity.RegistrationService.ts;

@Service
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class AccountActionService {
    public enum Purpose {PASSWORD_RESET,PASSWORD_CHANGE,ACCOUNT_DELETION}
    private final JdbcTemplate jdbc;
    private final RegistrationService limits;
    private final IdentityCrypto crypto;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(12);
    public AccountActionService(JdbcTemplate jdbc,RegistrationService limits,IdentityCrypto crypto){this.jdbc=jdbc;this.limits=limits;this.crypto=crypto;}
    record Account(UUID id,String email,String status,String hash){}
    record Code(UUID id,String hash,Instant expiry,int failures,UUID session){}
    record Grant(UUID user,UUID session,Instant expiry,boolean used){}
    public record Verified(String actionToken,long expiresIn){}
    private Optional<Account> lockByEmail(String email){
        return jdbc.query("SELECT id,email,status,password_hash FROM identity_users WHERE email=? FOR UPDATE",(r,i)->new Account(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4)),IdentityCrypto.email(email)).stream().findFirst();
    }
    private Optional<Account> lockById(UUID id){
        return jdbc.query("SELECT id,email,status,password_hash FROM identity_users WHERE id=? FOR UPDATE",(r,i)->new Account(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4)),id).stream().findFirst();
    }
    private boolean active(Account user){return "ACTIVE".equals(user.status());}
    private boolean sessionValid(UUID user,UUID session){
        return !jdbc.query("SELECT id FROM identity_sessions WHERE id=? AND user_id=? AND revoked_at IS NULL AND access_expires_at>now() FOR UPDATE",(r,i)->r.getObject(1,UUID.class),session,user).isEmpty();
    }
    private Optional<RegistrationService.Delivery> issue(Account user,Purpose purpose,UUID session,Instant now){
        String p=purpose.name();
        Long recent=jdbc.queryForObject("SELECT count(*) FROM identity_otp_challenges WHERE user_id=? AND purpose=? AND created_at>?",Long.class,user.id(),p,ts(now.minusSeconds(60)));
        Long hourly=jdbc.queryForObject("SELECT count(*) FROM identity_otp_challenges WHERE user_id=? AND purpose=? AND created_at>?",Long.class,user.id(),p,ts(now.minusSeconds(3600)));
        if(recent>0 || hourly>=5)return Optional.empty();
        jdbc.update("UPDATE identity_otp_challenges SET invalidated_at=? WHERE user_id=? AND purpose=? AND consumed_at IS NULL AND invalidated_at IS NULL",ts(now),user.id(),p);
        jdbc.update("UPDATE identity_action_grants SET invalidated_at=? WHERE user_id=? AND purpose=? AND consumed_at IS NULL AND invalidated_at IS NULL",ts(now),user.id(),p);
        UUID id=UUID.randomUUID();String otp=crypto.otp();
        jdbc.update("INSERT INTO identity_otp_challenges(id,user_id,purpose,otp_hash,created_at,expires_at,session_id) VALUES (?,?,?,?,?,?,?)",id,user.id(),p,crypto.digest(p+":"+id+":"+otp),ts(now),ts(now.plusSeconds(300)),session);
        return Optional.of(new RegistrationService.Delivery(user.email(),otp));
    }
    public record Requested(boolean authorized,Optional<RegistrationService.Delivery> delivery){}
    @Transactional
    public Requested requestAuthenticated(UUID userId,UUID session,String currentPassword,Purpose purpose,String ip){
        Instant now=Instant.now();
        if(purpose==Purpose.PASSWORD_RESET || !limits.quota("action-request-ip",ip,30,now) ||
            !limits.quota("action-request-user",userId.toString(),10,now) || !IdentityCrypto.validPassword(currentPassword))
            return new Requested(false,Optional.empty());
        var user=lockById(userId).filter(this::active);
        if(user.isEmpty() || !sessionValid(userId,session) || !passwords.matches(currentPassword,user.get().hash()))
            return new Requested(false,Optional.empty());
        return new Requested(true,issue(user.get(),purpose,session,now));
    }
    @Transactional
    public Optional<Verified> verifyAuthenticated(UUID userId,UUID session,Purpose purpose,String otp,String ip){
        Instant now=Instant.now();
        if(purpose==Purpose.PASSWORD_RESET || !limits.quota("action-verify-ip",ip,60,now))return Optional.empty();
        var user=lockById(userId).filter(this::active);
        if(user.isEmpty() || !sessionValid(userId,session))return Optional.empty();
        return verify(user.get(),purpose,session,otp,now);
    }
    @Transactional
    public boolean confirmDeletion(UUID userId,UUID session,String raw,String ip){
        Instant now=Instant.now();
        if(!limits.quota("delete-confirm-ip",ip,60,now))return false;
        return confirm(raw,Purpose.ACCOUNT_DELETION,userId,session,null,now);
    }
    @Transactional
    public boolean confirmChange(UUID userId,UUID session,String raw,String newPassword,String ip){
        Instant now=Instant.now();
        if(!IdentityCrypto.validPassword(newPassword) || !limits.quota("change-confirm-ip",ip,60,now))return false;
        return confirm(raw,Purpose.PASSWORD_CHANGE,userId,session,newPassword,now);
    }
    @Transactional
    public Optional<RegistrationService.Delivery> requestReset(String email,String ip){
        Instant now=Instant.now();
        if(!limits.quota("reset-request-ip",ip,30,now))return Optional.empty();
        return lockByEmail(email).filter(this::active).flatMap(user->issue(user,Purpose.PASSWORD_RESET,null,now));
    }
    @Transactional
    public Optional<Verified> verifyReset(String email,String otp,String ip){
        Instant now=Instant.now();
        if(!limits.quota("reset-verify-ip",ip,60,now))return Optional.empty();
        return lockByEmail(email).filter(this::active).flatMap(user->verify(user,Purpose.PASSWORD_RESET,null,otp,now));
    }
    private Optional<Verified> verify(Account user,Purpose purpose,UUID session,String otp,Instant now){
        String p=purpose.name();
        var rows=jdbc.query("SELECT id,otp_hash,expires_at,failed_attempts,session_id FROM identity_otp_challenges WHERE user_id=? AND purpose=? AND consumed_at IS NULL AND invalidated_at IS NULL FOR UPDATE",(r,i)->new Code(r.getObject(1,UUID.class),r.getString(2),r.getTimestamp(3).toInstant(),r.getInt(4),r.getObject(5,UUID.class)),user.id(),p);
        if(rows.isEmpty())return Optional.empty();
        var code=rows.getFirst();
        if(!Objects.equals(code.session(),session) || !code.expiry().isAfter(now) || code.failures()>=5)return Optional.empty();
        if(!crypto.matches(p+":"+code.id()+":"+otp,code.hash())){
            jdbc.update("UPDATE identity_otp_challenges SET failed_attempts=failed_attempts+1 WHERE id=?",code.id());
            return Optional.empty();
        }
        jdbc.update("UPDATE identity_otp_challenges SET consumed_at=? WHERE id=?",ts(now),code.id());
        String token=crypto.opaqueToken();
        jdbc.update("INSERT INTO identity_action_grants(token_hash,user_id,purpose,session_id,created_at,expires_at) VALUES (?,?,?,?,?,?)",crypto.digest("action:"+token),user.id(),p,session,ts(now),ts(now.plusSeconds(300)));
        return Optional.of(new Verified(token,300));
    }
    @Transactional
    public boolean confirmReset(String raw,String newPassword,String ip){
        Instant now=Instant.now();
        if(!IdentityCrypto.validPassword(newPassword) || !limits.quota("reset-confirm-ip",ip,60,now))return false;
        return confirm(raw,Purpose.PASSWORD_RESET,null,null,newPassword,now);
    }
    private boolean confirm(String raw,Purpose purpose,UUID expectedUser,UUID expectedSession,String newPassword,Instant now){
        String hash=crypto.digest("action:"+raw),p=purpose.name();
        var users=jdbc.query("SELECT user_id FROM identity_action_grants WHERE token_hash=? AND purpose=?",(r,i)->r.getObject(1,UUID.class),hash,p);
        if(users.isEmpty() || (expectedUser!=null && !expectedUser.equals(users.getFirst())))return false;
        var user=lockById(users.getFirst()).filter(this::active);
        if(user.isEmpty())return false;
        if(expectedSession!=null && !sessionValid(user.get().id(),expectedSession))return false;
        var grants=jdbc.query("SELECT user_id,session_id,expires_at,consumed_at IS NOT NULL OR invalidated_at IS NOT NULL FROM identity_action_grants WHERE token_hash=? AND purpose=? FOR UPDATE",(r,i)->new Grant(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getTimestamp(3).toInstant(),r.getBoolean(4)),hash,p);
        if(grants.isEmpty())return false;
        var grant=grants.getFirst();
        if(grant.used() || !grant.expiry().isAfter(now) || !Objects.equals(expectedSession,grant.session()))return false;
        jdbc.update("UPDATE identity_action_grants SET consumed_at=? WHERE token_hash=?",ts(now),hash);
        if(purpose==Purpose.ACCOUNT_DELETION){
            jdbc.update("UPDATE identity_users SET status='DELETED',deleted_at=?,updated_at=?,password_hash=NULL WHERE id=?",ts(now),ts(now),user.get().id());
        }else{
            jdbc.update("UPDATE identity_users SET password_hash=?,updated_at=? WHERE id=?",passwords.encode(newPassword),ts(now),user.get().id());
        }
        revokeAll(user.get().id(),now);
        return true;
    }
    private void revokeAll(UUID user,Instant now){
        jdbc.update("UPDATE identity_sessions SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL",ts(now),user);
        jdbc.update("UPDATE identity_otp_challenges SET invalidated_at=? WHERE user_id=? AND consumed_at IS NULL AND invalidated_at IS NULL",ts(now),user);
        jdbc.update("UPDATE identity_action_grants SET invalidated_at=? WHERE user_id=? AND consumed_at IS NULL AND invalidated_at IS NULL",ts(now),user);
    }
}
