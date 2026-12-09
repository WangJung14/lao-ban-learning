package com.laoban.offline.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.laoban.offline.application.port.in.OfflinePackageService;
import com.laoban.offline.application.port.in.OfflinePackageService.Metadata;
import com.laoban.offline.application.port.in.OfflinePackageService.Rights;
import com.laoban.offline.domain.OfflinePackageException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Profile("local | test")
@ConditionalOnProperty(name = "offline.package.enabled", havingValue = "true")
public class OfflinePackageController {
    private final OfflinePackageService service;

    public OfflinePackageController(OfflinePackageService service) {
        this.service = service;
    }

    public record RightsBody(
            @NotNull @Positive Long expectedAssetRowVersion,
            @JsonProperty(required = true) UUID expectedDecisionId,
            @NotNull Boolean allowed,
            @NotBlank String evidenceReference) {}

    @GetMapping("/admin/media/{id}/offline-rights")
    public ResponseEntity<OfflinePackageService.RightsStatus> rights(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.rights(actor(jwt), id));
    }

    @PostMapping("/admin/media/{id}/offline-rights")
    public ResponseEntity<Rights> decide(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody RightsBody body) {
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .body(
                        service.decide(
                                actor(jwt),
                                id,
                                body.expectedAssetRowVersion(),
                                body.expectedDecisionId(),
                                body.allowed(),
                                body.evidenceReference()));
    }

    @PostMapping("/admin/releases/{id}/offline-package")
    public ResponseEntity<Metadata> build(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.build(actor(jwt), id));
    }

    @GetMapping("/offline/levels/{id}/package")
    public ResponseEntity<Metadata> current(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.current(actor(jwt), id));
    }

    @GetMapping("/offline/packages/{id}/content")
    public ResponseEntity<byte[]> download(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        var result = service.download(actor(jwt), id);
        var m = result.metadata();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/zip"))
                .contentLength(result.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + id + ".zip\"")
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Content-SHA256", m.archiveSha256())
                .body(result.bytes());
    }

    private UUID actor(Jwt jwt) {
        if (jwt == null)
            throw new OfflinePackageException(
                    OfflinePackageException.Kind.FORBIDDEN, "Active account required");
        return UUID.fromString(jwt.getSubject());
    }

    @ExceptionHandler(OfflinePackageException.class)
    public ResponseEntity<ProblemDetail> failure(OfflinePackageException error) {
        HttpStatus status =
                switch (error.kind()) {
                    case NOT_FOUND -> HttpStatus.NOT_FOUND;
                    case INVALID -> HttpStatus.BAD_REQUEST;
                    case CONFLICT -> HttpStatus.CONFLICT;
                    case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                    case FORBIDDEN -> HttpStatus.FORBIDDEN;
                };
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(status, error.getMessage()));
    }
}
