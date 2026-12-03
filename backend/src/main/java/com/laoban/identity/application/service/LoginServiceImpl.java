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
public class LoginServiceImpl implements LoginService {
    private final UserRepository users;
    private final SessionRepository sessions;
    private final RateLimiter limits;
    private final AccessTokenIssuer issuer;
    private final TokenCrypto crypto;
    private final PasswordHasher passwords;
    private final String dummy;
    public LoginServiceImpl(UserRepository users, SessionRepository sessions, RateLimiter limits, AccessTokenIssuer issuer, TokenCrypto crypto, PasswordHasher passwords) {
        this.users = users; this.sessions = sessions; this.limits = limits; this.issuer = issuer; this.crypto = crypto; this.passwords = passwords;
        dummy = passwords.encode(UUID.randomUUID().toString());
    }
    @Override @Transactional
    public Optional<Tokens> login(String rawEmail, String password, String ip) {
        String email = IdentityPolicy.normalizeEmail(rawEmail);
        Instant now = Instant.now();
        if (!limits.acquire("login-ip", ip, 100, now) || !limits.acquire("login-email", email, 10, now)) return Optional.empty();
        if (!IdentityPolicy.validPassword(password)) return Optional.empty();
        var user = users.lockByEmail(email).orElse(null);
        boolean matches = passwords.matches(password, user == null || user.passwordHash() == null ? dummy : user.passwordHash());
        if (user == null || !matches || !user.isActive()) return Optional.empty();
        UUID session = UUID.randomUUID(), access = UUID.randomUUID();
        Instant expiry = now.plusSeconds(900);
        sessions.create(session, user.id(), now, expiry, access, now.plusSeconds(30L * 86400));
        return Optional.of(issue(user, session, access, now, expiry));
    }
    private Tokens issue(UserAccount user, UUID session, UUID access, Instant now, Instant expiry) {
        String refresh = crypto.opaqueToken();
        sessions.insertRefresh(crypto.digest("refresh:" + refresh), session, now);
        return new Tokens(issuer.issue(user.id(), user.role(), session, access, now, expiry), refresh, "Bearer",
            java.time.Duration.between(now, expiry).toSeconds());
    }
    @Override @Transactional
    public Optional<Tokens> refresh(String raw, String ip) {
        Instant now = Instant.now();
        if (!limits.acquire("refresh-ip", ip, 120, now)) return Optional.empty();
        String hash = crypto.digest("refresh:" + raw);
        var ref = sessions.findRefresh(hash).orElse(null);
        if (ref == null) return Optional.empty();
        // Keep the user -> session lock order used by all account mutations.
        var account = users.lockById(ref.user()).filter(UserAccount::isActive);
        var current = sessions.lockSession(ref.session());
        if (account.isEmpty() || current.isEmpty() || !current.get().canRefresh(now)) return Optional.empty();
        if (!sessions.consumeRefresh(hash, now)) {
            sessions.revoke(ref.user(), ref.session());
            return Optional.empty();
        }
        UUID access = UUID.randomUUID();
        Instant expiry = current.get().accessExpiry(now);
        sessions.rotate(ref.session(), access, expiry);
        return Optional.of(issue(account.get(), ref.session(), access, now, expiry));
    }
    @Override @Transactional(readOnly = true)
    public Optional<Me> me(UUID user) {
        return users.findActive(user).map(account -> new Me(account.id(), account.email(), account.role().name(), account.username(), account.fullName()));
    }
    @Override @Transactional
    public void logout(UUID user, UUID session) { sessions.revoke(user, session); }
}

