package com.laoban.media.api;

import com.laoban.media.application.model.UploadView;
import com.laoban.media.application.port.in.MediaUploadService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/media/uploads")
@Profile("local | test")
@ConditionalOnProperty(name = {"identity.enabled","media.storage.enabled"}, havingValue = "true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class MediaUploadController {
    private final MediaUploadService service;

    public MediaUploadController(MediaUploadService service) {
        this.service = service;
    }

    @io.swagger.v3.oas.annotations.Operation(requestBody =
        @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content =
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json",
                schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = UploadDeclarationSchema.class))),
        responses = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Created",
                content = @io.swagger.v3.oas.annotations.media.Content(schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = UploadView.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Replay",
                content = @io.swagger.v3.oas.annotations.media.Content(schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = UploadView.class)))
        })
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UploadView> initialize(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") UUID key, HttpServletRequest request) throws IOException {
        var result = service.initialize(actor(jwt), key, request.getInputStream(), request.getContentLengthLong());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.upload());
    }

    @GetMapping("/{id}")
    public UploadView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(actor(jwt), id);
    }

    @io.swagger.v3.oas.annotations.Operation(requestBody =
        @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content =
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/octet-stream",
                schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary"))))
    @PutMapping(value = "/{id}/content", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public UploadView stage(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                            HttpServletRequest request) throws IOException {
        return service.stage(actor(jwt), id, request.getInputStream(), request.getContentLengthLong());
    }

    @PostMapping("/{id}/complete")
    public UploadView complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.complete(actor(jwt), id);
    }

    /** Documentation only: raw request is decoded by the bounded upload codec. */
    public record UploadDeclarationSchema(
        @jakarta.validation.constraints.NotNull com.laoban.media.domain.MediaFormat format,
        @jakarta.validation.constraints.Positive long sizeBytes,
        @jakarta.validation.constraints.NotBlank String sha256,
        @jakarta.validation.constraints.NotNull com.laoban.media.domain.MediaDeclaration.SourceType sourceType,
        @jakarta.validation.constraints.NotBlank String provider,
        @jakarta.validation.constraints.NotBlank String sourceReference,
        @jakarta.validation.constraints.NotBlank String licenseReference,
        java.util.Map<String,Object> provenance) {}

    private static UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
