package com.laoban.identity.application.port.in;
public interface RegistrationService {
    void request(String email, String ip);
    boolean verify(String email, String otp, String password, String ip);
}
