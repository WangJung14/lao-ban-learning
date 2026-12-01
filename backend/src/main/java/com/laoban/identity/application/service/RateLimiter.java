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
import java.time.temporal.ChronoUnit;
@Service
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class RateLimiter {
    private final RateLimitRepository limits;
    private final TokenCrypto crypto;
    public RateLimiter(RateLimitRepository limits, TokenCrypto crypto) { this.limits = limits; this.crypto = crypto; }
    public boolean acquire(String scope, String subject, int limit, Instant now) {
        return limits.acquire(scope, crypto.digest(scope + ":" + subject), now.truncatedTo(ChronoUnit.HOURS), limit);
    }
}
