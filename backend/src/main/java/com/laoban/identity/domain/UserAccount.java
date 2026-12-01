package com.laoban.identity.domain;
import java.util.UUID;
public record UserAccount(UUID id, String email, String passwordHash, Role role, AccountStatus status, String username, String fullName) {
    public boolean isActive() { return status == AccountStatus.ACTIVE; }
    public boolean isPending() { return status == AccountStatus.PENDING_VERIFICATION; }
}

