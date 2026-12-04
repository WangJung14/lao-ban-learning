package com.laoban.release.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.laoban.release.application.port.in.ReleaseValidationService;
import com.laoban.release.domain.ReleaseValidation.Report;
import com.laoban.release.domain.ReleaseValidation.Request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/levels")
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class ReleaseValidationController {
    private final ReleaseValidationService service;

    public ReleaseValidationController(ReleaseValidationService service) {
        this.service = service;
    }

    public record Body(
            @NotNull UUID draftId,
            @NotNull @Positive Long expectedDraftVersion,
            @JsonProperty(required = true) UUID expectedActiveReleaseId) {}

    @PostMapping("/{id}/publish-validation")
    public Report validate(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody Body body) {
        return service.validate(
                UUID.fromString(jwt.getSubject()),
                id,
                new Request(
                        body.draftId(),
                        body.expectedDraftVersion(),
                        body.expectedActiveReleaseId()));
    }
}
