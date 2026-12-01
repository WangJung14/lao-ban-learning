package com.laoban.identity.domain;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class IdentityDomainTest {
    private final Instant now = Instant.parse("2026-12-01T00:00:00Z");
    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();

    @Test void accountStatusControlsEligibility() {
        for (AccountStatus status : AccountStatus.values()) {
            var account = new UserAccount(user, "demo@example.test", "synthetic", Role.USER, status, "demo_user", "Demo User");
            assertThat(account.isActive()).isEqualTo(status == AccountStatus.ACTIVE);
            assertThat(account.isPending()).isEqualTo(status == AccountStatus.PENDING_VERIFICATION);
        }
    }
    @Test void otpChecksExpiryAttemptsAndSession() {
        assertThat(new OtpChallenge(user,"hash",now.plusSeconds(1),4,session).canVerify(session,now)).isTrue();
        assertThat(new OtpChallenge(user,"hash",now,0,session).canVerify(session,now)).isFalse();
        assertThat(new OtpChallenge(user,"hash",now.plusSeconds(1),5,session).canVerify(session,now)).isFalse();
        assertThat(new OtpChallenge(user,"hash",now.plusSeconds(1),0,session).canVerify(UUID.randomUUID(),now)).isFalse();
    }
    @Test void grantsAreSingleUseAndSessionBound() {
        assertThat(new ActionGrant(user,session,now.plusSeconds(1),false).canConsume(session,now)).isTrue();
        assertThat(new ActionGrant(user,session,now.plusSeconds(1),true).canConsume(session,now)).isFalse();
        assertThat(new ActionGrant(user,session,now,false).canConsume(session,now)).isFalse();
        assertThat(new ActionGrant(user,session,now.plusSeconds(1),false).canConsume(null,now)).isFalse();
    }
    @Test void refreshExpiryIsBoundedBySession() {
        assertThat(new RefreshSession(now.plusSeconds(60),false).accessExpiry(now)).isEqualTo(now.plusSeconds(60));
        assertThat(new RefreshSession(now.plusSeconds(3600),false).accessExpiry(now)).isEqualTo(now.plusSeconds(900));
        assertThat(new RefreshSession(now,false).canRefresh(now)).isFalse();
        assertThat(new RefreshSession(now.plusSeconds(60),true).canRefresh(now)).isFalse();
    }
}
