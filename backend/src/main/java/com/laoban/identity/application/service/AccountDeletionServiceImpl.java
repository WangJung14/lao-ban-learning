package com.laoban.identity.application.service;

import java.util.Optional;
import java.util.UUID;
import com.laoban.identity.application.model.IdentityResults.Verified;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.laoban.identity.application.port.in.AccountDeletionService;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
public class AccountDeletionServiceImpl implements AccountDeletionService {
    private final AccountActionWorkflow workflow;

    AccountDeletionServiceImpl(AccountActionWorkflow workflow) {
        this.workflow = workflow;
    }

    @Override
    @Transactional
    public boolean requestDeletion(UUID user, UUID session, String currentPassword, String ip) {
        return workflow.requestDeletion(user, session, currentPassword, ip);
    }

    @Override
    @Transactional
    public Optional<Verified> verifyDeletion(UUID user, UUID session, String otp, String ip) {
        return workflow.verifyDeletion(user, session, otp, ip);
    }

    @Override
    @Transactional
    public boolean confirmDeletion(UUID user, UUID session, String token, String ip) {
        return workflow.confirmDeletion(user, session, token, ip);
    }
}
