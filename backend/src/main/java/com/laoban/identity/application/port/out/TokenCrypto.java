package com.laoban.identity.application.port.out;
public interface TokenCrypto {
    String otp();
    String opaqueToken();
    String digest(String value);
    boolean matches(String value, String hash);
}
