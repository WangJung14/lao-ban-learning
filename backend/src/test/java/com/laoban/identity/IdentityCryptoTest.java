package com.laoban.identity;
import com.laoban.identity.infrastructure.security.IdentityCrypto;
import com.laoban.identity.domain.IdentityPolicy;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class IdentityCryptoTest {
    private final IdentityCrypto crypto=new IdentityCrypto("unit-test-key-only-not-a-real-secret-123");
    @Test void otpFormatAndOpaqueToken(){
        for(int i=0;i<30;i++)assertThat(crypto.otp()).matches("[0-9]{6}");
        String token=crypto.opaqueToken();
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(crypto.opaqueToken()).isNotEqualTo(token);
    }
    @Test void hmacSeparatesPurposesAndRejectsWrongCode(){
        String input="PASSWORD_RESET:synthetic-id:012345",hash=crypto.digest(input);
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(crypto.matches(input,hash)).isTrue();
        assertThat(crypto.matches("PASSWORD_CHANGE:synthetic-id:012345",hash)).isFalse();
        assertThat(crypto.matches("PASSWORD_RESET:synthetic-id:012346",hash)).isFalse();
    }
    @Test void bcryptInputBoundsAndNormalization(){
        assertThat(IdentityPolicy.validPassword("a".repeat(72))).isTrue();
        assertThat(IdentityPolicy.validPassword("a".repeat(73))).isFalse();
        assertThat(IdentityPolicy.validPassword("中".repeat(25))).isFalse();
        assertThat(IdentityPolicy.validPassword("short")).isFalse();
        assertThat(IdentityPolicy.normalizeEmail(" USER@Example.TEST ")).isEqualTo("user@example.test");
        assertThatThrownBy(()->new IdentityCrypto("short")).isInstanceOf(IllegalArgumentException.class);
    }
}
