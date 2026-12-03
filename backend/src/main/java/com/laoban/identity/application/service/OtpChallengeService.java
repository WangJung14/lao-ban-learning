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
import org.springframework.context.ApplicationEventPublisher;
import com.laoban.identity.application.model.OtpDelivery;
@Service
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class OtpChallengeService {
    private final OtpRepository challenges;
    private final GrantRepository grants;
    private final TokenCrypto crypto;
    private final ApplicationEventPublisher events;
    public OtpChallengeService(OtpRepository challenges, GrantRepository grants, TokenCrypto crypto, ApplicationEventPublisher events) {
        this.challenges = challenges; this.grants = grants; this.crypto = crypto; this.events = events;
    }
    // Called only within a transaction holding the user row lock.
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean issue(UserAccount user, OtpPurpose purpose, UUID session, Instant now) {
        if (challenges.countSince(user.id(), purpose, now.minusSeconds(60)) > 0 ||
            challenges.countSince(user.id(), purpose, now.minusSeconds(3600)) >= 5) return false;
        challenges.invalidate(user.id(), purpose, now);
        if (purpose != OtpPurpose.EMAIL_VERIFICATION) grants.invalidate(user.id(), purpose, now);
        UUID id = UUID.randomUUID();
        String otp = crypto.otp();
        challenges.insert(id, user.id(), purpose, crypto.digest(purpose.name() + ":" + id + ":" + otp), now, now.plusSeconds(300), session);
        events.publishEvent(new OtpDelivery(user.email(), otp, purpose));
        return true;
    }
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean verify(UUID user, OtpPurpose purpose, UUID session, String otp, Instant now) {
        var result = challenges.lockLive(user, purpose);
        if (result.isEmpty() || !result.get().canVerify(session, now)) return false;
        var code = result.get();
        if (!crypto.matches(purpose.name() + ":" + code.id() + ":" + otp, code.hash())) {
            challenges.fail(code.id());
            return false;
        }
        challenges.consume(code.id(), now);
        return true;
    }
}

