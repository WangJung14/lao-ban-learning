package com.laoban.identity.application.port.in;

import com.laoban.identity.application.model.RegisterCommand;
import com.laoban.identity.application.model.IdentityResults.RegistrationStarted;

public interface RegistrationService {
    RegistrationStarted request(RegisterCommand command, String ip);
    void resend(String email, String registrationToken, String ip);
    boolean verify(String email, String registrationToken, String otp, String ip);
}
