package com.laoban.identity.application.service;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.domain.*;
import com.laoban.identity.application.port.out.*;
import com.laoban.identity.application.port.in.*;
import com.laoban.identity.application.model.IdentityResults.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class RegistrationServiceImpl implements RegistrationService {
    private final UserRepository users;
    private final RateLimiter limits;
    private final OtpChallengeService otp;
    private final PasswordHasher passwords;
    public RegistrationServiceImpl(UserRepository users, RateLimiter limits, OtpChallengeService otp, PasswordHasher passwords) {
        this.users = users; this.limits = limits; this.otp = otp; this.passwords = passwords;
    }
    @Override @Transactional
    public void request(String rawEmail, String ip) {
        String email = IdentityPolicy.normalizeEmail(rawEmail);
        Instant now = Instant.now();
        if (!limits.acquire("signup-ip", ip, 30, now)) return;
        users.createPending(UUID.randomUUID(), email);
        users.lockByEmail(email).filter(UserAccount::isPending)
            .ifPresent(user -> otp.issue(user, OtpPurpose.EMAIL_VERIFICATION, null, now));
    }
    @Override @Transactional
    public boolean verify(String email, String code, String password, String ip) {
        Instant now = Instant.now();
        if (!IdentityPolicy.validPassword(password) || !limits.acquire("verify-ip", ip, 60, now)) return false;
        var user = users.lockByEmail(IdentityPolicy.normalizeEmail(email)).filter(UserAccount::isPending);
        if (user.isEmpty() || !otp.verify(user.get().id(), OtpPurpose.EMAIL_VERIFICATION, null, code, now)) return false;
        users.activate(user.get().id(), passwords.encode(password), now);
        return true;
    }
}
