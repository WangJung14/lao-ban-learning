package com.laoban.identity;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class RegistrationService {
    private final JdbcTemplate jdbc;
    private final IdentityCrypto crypto;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(12);
    public RegistrationService(JdbcTemplate jdbc,IdentityCrypto crypto){this.jdbc=jdbc;this.crypto=crypto;}
    public record Delivery(String email,String otp){}
    record Account(UUID id,String status){}
    record Challenge(UUID id,String hash,Instant expires,int failures){}
    static Timestamp ts(Instant value){return Timestamp.from(value);}
    boolean quota(String scope,String subject,int limit,Instant now){
        return !jdbc.query("""
            INSERT INTO identity_rate_windows(scope,subject_hash,window_start,attempts) VALUES (?,?,?,1)
            ON CONFLICT(scope,subject_hash,window_start) DO UPDATE SET attempts=identity_rate_windows.attempts+1
            WHERE identity_rate_windows.attempts < ? RETURNING attempts
            """,(r,i)->r.getInt(1),scope,crypto.digest(scope+":"+subject),ts(now.truncatedTo(ChronoUnit.HOURS)),limit).isEmpty();
    }
    @Transactional
    public Optional<Delivery> request(String rawEmail,String ip){
        String email=IdentityCrypto.email(rawEmail);
        Instant now=Instant.now();
        if(!quota("signup-ip",ip,30,now))return Optional.empty();
        jdbc.update("INSERT INTO identity_users(id,email,status) VALUES (?,?,'PENDING_VERIFICATION') ON CONFLICT(email) DO NOTHING",UUID.randomUUID(),email);
        Account user=jdbc.queryForObject("SELECT id,status FROM identity_users WHERE email=? FOR UPDATE",(r,i)->new Account(r.getObject(1,UUID.class),r.getString(2)),email);
        if(!"PENDING_VERIFICATION".equals(user.status()))return Optional.empty();
        Long recent=jdbc.queryForObject("SELECT count(*) FROM identity_otp_challenges WHERE user_id=? AND purpose='EMAIL_VERIFICATION' AND created_at>?",Long.class,user.id(),ts(now.minusSeconds(60)));
        Long hourly=jdbc.queryForObject("SELECT count(*) FROM identity_otp_challenges WHERE user_id=? AND purpose='EMAIL_VERIFICATION' AND created_at>?",Long.class,user.id(),ts(now.minusSeconds(3600)));
        if(recent>0 || hourly>=5)return Optional.empty();
        jdbc.update("UPDATE identity_otp_challenges SET invalidated_at=? WHERE user_id=? AND purpose='EMAIL_VERIFICATION' AND consumed_at IS NULL AND invalidated_at IS NULL",ts(now),user.id());
        UUID id=UUID.randomUUID(); String otp=crypto.otp();
        jdbc.update("INSERT INTO identity_otp_challenges(id,user_id,purpose,otp_hash,created_at,expires_at) VALUES (?,?,'EMAIL_VERIFICATION',?,?,?)",id,user.id(),crypto.digest("EMAIL_VERIFICATION:"+id+":"+otp),ts(now),ts(now.plusSeconds(300)));
        return Optional.of(new Delivery(email,otp));
    }
    @Transactional
    public boolean verify(String rawEmail,String otp,String password,String ip){
        Instant now=Instant.now();
        if(!IdentityCrypto.validPassword(password) || !quota("verify-ip",ip,60,now))return false;
        List<Account> users=jdbc.query("SELECT id,status FROM identity_users WHERE email=? FOR UPDATE",(r,i)->new Account(r.getObject(1,UUID.class),r.getString(2)),IdentityCrypto.email(rawEmail));
        if(users.isEmpty() || !"PENDING_VERIFICATION".equals(users.getFirst().status()))return false;
        UUID user=users.getFirst().id();
        List<Challenge> codes=jdbc.query("SELECT id,otp_hash,expires_at,failed_attempts FROM identity_otp_challenges WHERE user_id=? AND purpose='EMAIL_VERIFICATION' AND consumed_at IS NULL AND invalidated_at IS NULL FOR UPDATE",(r,i)->new Challenge(r.getObject(1,UUID.class),r.getString(2),r.getTimestamp(3).toInstant(),r.getInt(4)),user);
        if(codes.isEmpty())return false;
        Challenge code=codes.getFirst();
        if(!code.expires().isAfter(now) || code.failures()>=5)return false;
        if(!crypto.matches("EMAIL_VERIFICATION:"+code.id()+":"+otp,code.hash())){
            jdbc.update("UPDATE identity_otp_challenges SET failed_attempts=failed_attempts+1 WHERE id=?",code.id());
            return false;
        }
        jdbc.update("UPDATE identity_users SET password_hash=?,status='ACTIVE',email_verified_at=?,updated_at=? WHERE id=?",passwords.encode(password),ts(now),ts(now),user);
        jdbc.update("UPDATE identity_otp_challenges SET consumed_at=? WHERE id=?",ts(now),code.id());
        return true;
    }
}
