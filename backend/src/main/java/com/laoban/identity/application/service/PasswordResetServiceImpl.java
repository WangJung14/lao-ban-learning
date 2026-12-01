package com.laoban.identity.application.service;

import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.model.IdentityResults.Verified;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.laoban.identity.application.port.in.PasswordResetService;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
public class PasswordResetServiceImpl implements PasswordResetService {
    private final AccountActionWorkflow workflow;

    PasswordResetServiceImpl(AccountActionWorkflow workflow) {
        this.workflow = workflow;
    }

    @Override
    @Transactional
    public void requestReset(String email, String ip) {
        workflow.requestReset(email, ip);
    }

    @Override
    @Transactional
    public Optional<Verified> verifyReset(String email, String otp, String ip) {
        return workflow.verifyReset(email, otp, ip);
    }

    @Override
    @Transactional
    public boolean confirmReset(String token, String newPassword, String ip) {
        return workflow.confirmReset(token, newPassword, ip);
    }
}
