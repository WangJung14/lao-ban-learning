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

    @PutMapping(value = "/{id}/content", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public UploadView stage(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                            HttpServletRequest request) throws IOException {
        return service.stage(actor(jwt), id, request.getInputStream(), request.getContentLengthLong());
    }

    @PostMapping("/{id}/complete")
    public UploadView complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.complete(actor(jwt), id);
    }

    private static UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
