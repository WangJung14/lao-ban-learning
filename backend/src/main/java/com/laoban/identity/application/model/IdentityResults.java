package com.laoban.identity.application.model;
import java.util.UUID;
public final class IdentityResults {
    private IdentityResults() {}
    public record Tokens(String accessToken, String refreshToken, String tokenType, long expiresIn) {}
    public record Me(UUID id, String email, String role, String username, String fullName) {}
    public record RegistrationStarted(String registrationToken) {}
    public record Verified(String actionToken, long expiresIn) {}
}

