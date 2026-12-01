package com.laoban.identity.application;

import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.service.LoginServiceImpl;
import com.laoban.identity.application.service.RateLimiter;
import com.laoban.identity.application.port.out.*;
import com.laoban.identity.domain.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.assertThat;

class LoginServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final RateLimiter limits = mock(RateLimiter.class);
    private final AccessTokenIssuer issuer = mock(AccessTokenIssuer.class);
    private final TokenCrypto crypto = mock(TokenCrypto.class);
    private final PasswordHasher passwords = mock(PasswordHasher.class);

    @Test void validLoginDelegatesPersistenceAndTokenCreation() {
        var id = UUID.randomUUID();
        when(limits.acquire(anyString(), anyString(), anyInt(), any())).thenReturn(true);
        when(users.lockByEmail("demo@example.test")).thenReturn(Optional.of(new UserAccount(id,"demo@example.test","hash",Role.USER,AccountStatus.ACTIVE,"demo_user","Demo User")));
        when(passwords.matches("Strong-Test-123!","hash")).thenReturn(true);
        when(crypto.opaqueToken()).thenReturn("refresh");
        when(crypto.digest("refresh:refresh")).thenReturn("hashed-refresh");
        when(issuer.issue(eq(id),eq(Role.USER),any(),any(),any(),any())).thenReturn("access");
        var service = new LoginServiceImpl(users,sessions,limits,issuer,crypto,passwords);
        var result = service.login("DEMO@example.test","Strong-Test-123!","127.0.0.1").orElseThrow();
        assertThat(result.accessToken()).isEqualTo("access");
        assertThat(result.refreshToken()).isEqualTo("refresh");
        verify(sessions).create(any(),eq(id),any(),any(),any(),any());
        verify(sessions).insertRefresh(eq("hashed-refresh"),any(),any());
    }
    @Test void wrongPasswordNeverCreatesSession() {
        when(limits.acquire(anyString(), anyString(), anyInt(), any())).thenReturn(true);
        when(users.lockByEmail("demo@example.test")).thenReturn(Optional.of(new UserAccount(UUID.randomUUID(),"demo@example.test","hash",Role.USER,AccountStatus.ACTIVE,"demo_user","Demo User")));
        var service = new LoginServiceImpl(users,sessions,limits,issuer,crypto,passwords);
        assertThat(service.login("demo@example.test","Wrong-Test-123!","127.0.0.1")).isEmpty();
        verifyNoInteractions(sessions,issuer,crypto);
    }
}
