package com.laoban.identity.application.service;

import com.laoban.identity.application.model.IdentityResults.RegistrationStarted;
import com.laoban.identity.application.model.RegisterCommand;
import com.laoban.identity.application.port.in.RegistrationService;
import com.laoban.identity.application.port.out.PendingRegistrationRepository;
import com.laoban.identity.application.port.out.PasswordHasher;
import com.laoban.identity.application.port.out.TokenCrypto;
import com.laoban.identity.application.port.out.UserRepository;
import com.laoban.identity.domain.IdentityPolicy;
import com.laoban.identity.domain.OtpPurpose;
import com.laoban.identity.domain.PendingRegistration;
import com.laoban.identity.domain.RegistrationProfile;
import com.laoban.identity.domain.UserAccount;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
public class RegistrationServiceImpl implements RegistrationService {
    private final UserRepository users;
    private final PendingRegistrationRepository drafts;
    private final RateLimiter limits;
    private final OtpChallengeService otp;
    private final PasswordHasher passwords;
    private final TokenCrypto crypto;

    public RegistrationServiceImpl(UserRepository users, PendingRegistrationRepository drafts,
            RateLimiter limits, OtpChallengeService otp, PasswordHasher passwords, TokenCrypto crypto) {
        this.users = users;
        this.drafts = drafts;
        this.limits = limits;
        this.otp = otp;
        this.passwords = passwords;
        this.crypto = crypto;
    }

    @Override
    @Transactional
    public RegistrationStarted request(RegisterCommand command, String ip) {
        var profile = new RegistrationProfile(command.username(), command.fullName());
        if (!IdentityPolicy.validPassword(command.password())) {
            throw new IllegalArgumentException("Invalid password length");
        }
        String email = IdentityPolicy.normalizeEmail(command.email());
        Instant now = Instant.now();
        // Always return an opaque value, including suppressed requests, to avoid exposing email existence.
        String token = crypto.opaqueToken();
        var response = new RegistrationStarted(token);
        if (!limits.acquire("signup-ip", ip, 30, now)) return response;
        users.createPending(UUID.randomUUID(), email);
        var user = users.lockByEmail(email).filter(UserAccount::isPending);
        if (user.isEmpty()) return response;
        UUID id = user.get().id();
        // Never replace details during a suppressed resend. A new accepted signup supersedes the old proof.
        if (!otp.issue(user.get(), OtpPurpose.EMAIL_VERIFICATION, null, now)) return response;
        drafts.save(id, new PendingRegistration(profile, passwords.encode(command.password()),
            crypto.digest("registration:" + token), now.plusSeconds(1800)));
        return response;
    }

    @Override
    @Transactional
    public void resend(String email, String registrationToken, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("signup-ip", ip, 30, now)) return;
        var user = users.lockByEmail(IdentityPolicy.normalizeEmail(email)).filter(UserAccount::isPending);
        if (user.isEmpty() || matchingDraft(user.get().id(), registrationToken, now).isEmpty()) return;
        otp.issue(user.get(), OtpPurpose.EMAIL_VERIFICATION, null, now);
    }

    @Override
    @Transactional
    public boolean verify(String email, String registrationToken, String code, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("verify-ip", ip, 60, now)) return false;
        var user = users.lockByEmail(IdentityPolicy.normalizeEmail(email)).filter(UserAccount::isPending);
        if (user.isEmpty()) return false;
        UUID id = user.get().id();
        var draft = matchingDraft(id, registrationToken, now);
        if (draft.isEmpty() || !otp.verify(id, OtpPurpose.EMAIL_VERIFICATION, null, code, now)) return false;
        users.activate(id, draft.get().profile(), draft.get().passwordHash(), now);
        drafts.delete(id);
        return true;
    }

    private Optional<PendingRegistration> matchingDraft(UUID id, String token, Instant now) {
        return drafts.find(id).filter(draft -> draft.isLive(now)
            && crypto.matches("registration:" + token, draft.tokenHash()));
    }
}
