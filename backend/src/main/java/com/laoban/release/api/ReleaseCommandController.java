package com.laoban.release.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.laoban.release.application.port.in.ReleaseCommandService;
import com.laoban.release.domain.ReleaseCommands.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@Profile("local | test")
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class ReleaseCommandController {
    private final ReleaseCommandService service;

    public ReleaseCommandController(ReleaseCommandService service) {
        this.service = service;
    }

    private UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    public record RightsBody(
            @NotBlank String contentDigest,
            @JsonProperty(required = true) @Positive Long expectedDraftVersion,
            @JsonProperty(required = true) UUID expectedDecisionId,
            @NotBlank String status,
            @NotNull Boolean offlineAllowed,
            @NotBlank String evidenceReference,
            @NotBlank String reason) {}

    public record VersionBody(
            @NotNull @Positive Long expectedDraftVersion,
            @NotBlank String version,
            @NotBlank String reason) {}

    public record PublishBody(
            @NotNull UUID draftId,
            @NotNull @Positive Long expectedDraftVersion,
            @JsonProperty(required = true) UUID expectedActiveReleaseId,
            @NotBlank String validationDigest,
            @NotBlank String reason) {}

    public record RollbackBody(
            @NotNull UUID targetReleaseId,
            @NotNull UUID expectedActiveReleaseId,
            @NotBlank String reason) {}

    @PatchMapping("/releases/{id}/version")
    public AdminRelease label(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody VersionBody b) {
        return service.label(
                actor(jwt),
                id,
                new VersionLabel(b.expectedDraftVersion(), b.version(), b.reason()));
    }

    @PostMapping("/releases/{id}/text-rights")
    public ResponseEntity<Decision> rights(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody RightsBody b) {
        return ResponseEntity.status(201)
                .body(
                        service.rights(
                                actor(jwt),
                                id,
                                new TextRights(
                                        b.contentDigest(),
                                        b.expectedDraftVersion(),
                                        b.expectedDecisionId(),
                                        b.status(),
                                        b.offlineAllowed(),
                                        b.evidenceReference(),
                                        b.reason())));
    }

    @PostMapping("/levels/{id}/publish")
    public Result publish(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody PublishBody b) {
        return service.publish(
                actor(jwt),
                id,
                new Publish(
                        b.draftId(),
                        b.expectedDraftVersion(),
                        b.expectedActiveReleaseId(),
                        b.validationDigest(),
                        b.reason()));
    }

    @PostMapping("/levels/{id}/rollback")
    public Result rollback(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody RollbackBody b) {
        return service.rollback(
                actor(jwt),
                id,
                new Rollback(b.targetReleaseId(), b.expectedActiveReleaseId(), b.reason()));
    }

    @GetMapping("/releases/{id}")
    public AdminRelease get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(actor(jwt), id);
    }

    @GetMapping("/levels/{id}/releases")
    public Page list(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.list(actor(jwt), id, page, size);
    }
}
