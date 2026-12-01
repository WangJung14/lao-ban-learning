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
import static com.laoban.identity.domain.OtpPurpose.*;
@Service
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class AccountActionServiceImpl implements PasswordResetService, PasswordChangeService, AccountDeletionService {
    private final UserRepository users;
    private final SessionRepository sessions;
    private final OtpRepository challenges;
    private final GrantRepository grants;
    private final OtpChallengeService otp;
    private final RateLimiter limits;
    private final TokenCrypto crypto;
    private final PasswordHasher passwords;
    public AccountActionServiceImpl(UserRepository users, SessionRepository sessions, OtpRepository challenges, GrantRepository grants,
            OtpChallengeService otp, RateLimiter limits, TokenCrypto crypto, PasswordHasher passwords) {
        this.users = users; this.sessions = sessions; this.challenges = challenges; this.grants = grants;
        this.otp = otp; this.limits = limits; this.crypto = crypto; this.passwords = passwords;
    }
    @Override @Transactional
    public void requestReset(String email, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("reset-request-ip", ip, 30, now)) return;
        users.lockByEmail(IdentityPolicy.normalizeEmail(email)).filter(UserAccount::isActive)
            .ifPresent(user -> otp.issue(user, PASSWORD_RESET, null, now));
    }
    @Override @Transactional
    public Optional<Verified> verifyReset(String email, String code, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("reset-verify-ip", ip, 60, now)) return Optional.empty();
        return users.lockByEmail(IdentityPolicy.normalizeEmail(email)).filter(UserAccount::isActive)
            .flatMap(user -> verify(user, PASSWORD_RESET, null, code, now));
    }
    @Override @Transactional
    public boolean confirmReset(String raw, String newPassword, String ip) {
        Instant now = Instant.now();
        if (!IdentityPolicy.validPassword(newPassword) || !limits.acquire("reset-confirm-ip", ip, 60, now)) return false;
        return confirm(raw, PASSWORD_RESET, null, null, newPassword, now);
    }
    @Override @Transactional
    public boolean requestChange(UUID user, UUID session, String password, String ip) {
        return requestAuthenticated(user, session, password, PASSWORD_CHANGE, ip);
    }
    @Override @Transactional
    public boolean requestDeletion(UUID user, UUID session, String password, String ip) {
        return requestAuthenticated(user, session, password, ACCOUNT_DELETION, ip);
    }
    private boolean requestAuthenticated(UUID id, UUID session, String password, OtpPurpose purpose, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("action-request-ip", ip, 30, now) ||
            !limits.acquire("action-request-user", id.toString(), 10, now) || !IdentityPolicy.validPassword(password)) return false;
        var user = users.lockById(id).filter(UserAccount::isActive);
        if (user.isEmpty() || !sessions.lockActive(id, session) || !passwords.matches(password, user.get().passwordHash())) return false;
        otp.issue(user.get(), purpose, session, now);
        return true;
    }
    @Override @Transactional
    public Optional<Verified> verifyChange(UUID user, UUID session, String code, String ip) {
        return verifyAuthenticated(user, session, PASSWORD_CHANGE, code, ip);
    }
    @Override @Transactional
    public Optional<Verified> verifyDeletion(UUID user, UUID session, String code, String ip) {
        return verifyAuthenticated(user, session, ACCOUNT_DELETION, code, ip);
    }
    private Optional<Verified> verifyAuthenticated(UUID id, UUID session, OtpPurpose purpose, String code, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("action-verify-ip", ip, 60, now)) return Optional.empty();
        var user = users.lockById(id).filter(UserAccount::isActive);
        if (user.isEmpty() || !sessions.lockActive(id, session)) return Optional.empty();
        return verify(user.get(), purpose, session, code, now);
    }
    private Optional<Verified> verify(UserAccount user, OtpPurpose purpose, UUID session, String code, Instant now) {
        if (!otp.verify(user.id(), purpose, session, code, now)) return Optional.empty();
        String token = crypto.opaqueToken();
        grants.insert(crypto.digest("action:" + token), user.id(), purpose, session, now, now.plusSeconds(300));
        return Optional.of(new Verified(token, 300));
    }
    @Override @Transactional
    public boolean confirmChange(UUID user, UUID session, String raw, String newPassword, String ip) {
        Instant now = Instant.now();
        if (!IdentityPolicy.validPassword(newPassword) || !limits.acquire("change-confirm-ip", ip, 60, now)) return false;
        return confirm(raw, PASSWORD_CHANGE, user, session, newPassword, now);
    }
    @Override @Transactional
    public boolean confirmDeletion(UUID user, UUID session, String raw, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("delete-confirm-ip", ip, 60, now)) return false;
        return confirm(raw, ACCOUNT_DELETION, user, session, null, now);
    }
    private boolean confirm(String raw, OtpPurpose purpose, UUID expectedUser, UUID expectedSession, String password, Instant now) {
        String hash = crypto.digest("action:" + raw);
        var id = grants.findUser(hash, purpose);
        if (id.isEmpty() || (expectedUser != null && !expectedUser.equals(id.get()))) return false;
        var user = users.lockById(id.get()).filter(UserAccount::isActive);
        if (user.isEmpty() || (expectedSession != null && !sessions.lockActive(id.get(), expectedSession))) return false;
        var grant = grants.lock(hash, purpose);
        if (grant.isEmpty() || !grant.get().canConsume(expectedSession, now)) return false;
        grants.consume(hash, now);
        if (purpose == ACCOUNT_DELETION) users.softDelete(id.get(), now);
        else users.changePassword(id.get(), passwords.encode(password), now);
        sessions.revokeAll(id.get(), now);
        challenges.invalidateAll(id.get(), now);
        grants.invalidateAll(id.get(), now);
        return true;
    }
}
