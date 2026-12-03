package com.laoban.identity.application.service;

import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.model.IdentityResults.Verified;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.laoban.identity.application.port.in.PasswordChangeService;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
public class PasswordChangeServiceImpl implements PasswordChangeService {
    private final AccountActionWorkflow workflow;

    PasswordChangeServiceImpl(AccountActionWorkflow workflow) {
        this.workflow = workflow;
    }

    @Override
    @Transactional
    public boolean requestChange(UUID user, UUID session, String currentPassword, String ip) {
        return workflow.requestChange(user, session, currentPassword, ip);
    }

    @Override
    @Transactional
    public Optional<Verified> verifyChange(UUID user, UUID session, String otp, String ip) {
        return workflow.verifyChange(user, session, otp, ip);
    }

    @Override
    @Transactional
    public boolean confirmChange(UUID user, UUID session, String token, String newPassword, String ip) {
        return workflow.confirmChange(user, session, token, newPassword, ip);
    }
}
