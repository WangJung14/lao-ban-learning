package com.laoban.identity.infrastructure.security;
import com.laoban.identity.application.port.out.PasswordHasher;
import org.springframework.stereotype.Component;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
@Component
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class BCryptPasswordHasher implements PasswordHasher {
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    @Override public String encode(String value) { return encoder.encode(value); }
    @Override public boolean matches(String value, String hash) { return encoder.matches(value, hash); }
}
