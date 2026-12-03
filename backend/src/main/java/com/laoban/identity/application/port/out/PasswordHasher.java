package com.laoban.identity.application.port.out;
public interface PasswordHasher {
    String encode(String value);
    boolean matches(String value, String hash);
}
