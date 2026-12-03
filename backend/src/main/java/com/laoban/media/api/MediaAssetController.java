package com.laoban.media.api;

import com.laoban.media.application.model.AssetView;
import com.laoban.media.application.model.MediaRecords.*;
import com.laoban.media.application.port.in.MediaAssetService;
import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/media")
@Profile("local | test")
@ConditionalOnProperty(name={"identity.enabled","media.storage.enabled"},havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class MediaAssetController {
    private final MediaAssetService service;
    public MediaAssetController(MediaAssetService service){this.service=service;}
    public record Review(@NotNull MediaAssetState.Review decision,@NotBlank @Size(max=500) String reason,@NotNull @Positive Long expectedRowVersion){}
    public record Rights(@NotNull MediaAssetState.Rights decision,@NotBlank @Size(max=500) String reason,@NotNull @Positive Long expectedRowVersion){}
    public record Archive(@NotBlank @Size(max=500) String reason,@NotNull @Positive Long expectedRowVersion){}
    private static UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @GetMapping public Page<AssetView> list(@AuthenticationPrincipal Jwt jwt,
        @RequestParam(required=false) MediaType mediaType,@RequestParam(required=false) MediaAssetState.Status status,
        @RequestParam(required=false) MediaAssetState.Review reviewStatus,@RequestParam(required=false) MediaAssetState.Rights rightsStatus,
        @RequestParam(required=false) String sha256,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return service.list(actor(jwt),new AssetFilter(mediaType,status,reviewStatus,rightsStatus,sha256),page,size);
    }
    @GetMapping("/{id}") public AssetView get(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.get(actor(jwt),id);}
    @GetMapping("/{id}/references") public Page<Reference> references(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.references(actor(jwt),id,page,size);}
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Verified media bytes",
        content = {
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "audio/mpeg", schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary")),
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "image/png", schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary")),
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "image/jpeg", schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary")),
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "image/webp", schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary")),
            @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary"))
        })
    @GetMapping(value = "/{id}/preview", produces = {"audio/mpeg", "image/png", "image/jpeg", "image/webp", "application/json"}) public ResponseEntity<byte[]> preview(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){
        var preview=service.preview(actor(jwt),id);
        String mime=switch(preview.format()){case MP3->"audio/mpeg";case PNG->"image/png";case JPEG->"image/jpeg";case WEBP->"image/webp";case HANZI_WRITER_JSON->"application/json";};
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.parseMediaType(mime)).cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff").contentLength(preview.bytes().length).body(preview.bytes());
    }
    @PostMapping("/{id}/review") public AssetView review(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Review body){
        return service.review(actor(jwt),id,body.expectedRowVersion(),body.decision(),body.reason());}
    @PostMapping("/{id}/rights") public AssetView rights(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Rights body){
        return service.rights(actor(jwt),id,body.expectedRowVersion(),body.decision(),body.reason());}
    @PostMapping("/{id}/archive") public AssetView archive(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Archive body){
        return service.archive(actor(jwt),id,body.expectedRowVersion(),body.reason());}
}
