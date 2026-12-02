package com.laoban.media.api;

import com.laoban.media.application.model.*;
import com.laoban.media.application.model.RevisionMediaView.*;
import com.laoban.media.application.port.in.MediaAssociationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController @RequestMapping("/api/v1/admin")
@Profile("local | test")
@ConditionalOnProperty(name={"identity.enabled","media.storage.enabled"},havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class MediaAssociationController {
    private final MediaAssociationService service;
    public MediaAssociationController(MediaAssociationService service){this.service=service;}
    public record AudioInput(@NotNull UUID assetId,@NotBlank String reading,@NotBlank String locale,@NotNull Boolean isDefault){
        Audio value(){return new Audio(assetId,reading,locale,isDefault);}
    }
    public record ImageInput(@NotNull UUID assetId,@NotNull @PositiveOrZero Integer position,String altText){
        Image value(){return new Image(assetId,position,altText);}
    }
    public record StrokeInput(@NotNull UUID assetId,@NotBlank String strokeVersion){
        Stroke value(){return new Stroke(assetId,strokeVersion);}
    }
    public record WordAudio(@NotNull UUID draftId,@NotNull @Positive Integer expectedRevisionNo,@NotNull @Size(max=100) List<@NotNull @Valid AudioInput> items){}
    public record WordImages(@NotNull UUID draftId,@NotNull @Positive Integer expectedRevisionNo,@NotNull @Size(max=100) List<@NotNull @Valid ImageInput> items){}
    public record CharacterAudio(@NotNull @Positive Integer expectedRevisionNo,@NotNull @Size(max=100) List<@NotNull @Valid AudioInput> items){}
    public record CharacterStroke(@NotNull @Positive Integer expectedRevisionNo,@NotNull @Size(max=1) List<@NotNull @Valid StrokeInput> items){}
    private static UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @GetMapping("/words/{id}/media")
    public RevisionMediaView readWord(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestParam UUID draftId, @RequestParam(required = false) Integer revisionNo) {
        return service.readWord(actor(jwt), draftId, id, revisionNo);
    }

    @GetMapping("/characters/{id}/media")
    public RevisionMediaView readCharacter(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestParam(required = false) Integer revisionNo) {
        return service.readCharacter(actor(jwt), id, revisionNo);
    }

    @PutMapping("/words/{id}/audio") public RevisionMediaView wordAudio(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody WordAudio body){
        return service.wordAudio(actor(jwt),body.draftId(),id,body.expectedRevisionNo(),body.items().stream().map(AudioInput::value).toList());}
    @PutMapping("/words/{id}/images") public RevisionMediaView wordImages(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody WordImages body){
        return service.wordImages(actor(jwt),body.draftId(),id,body.expectedRevisionNo(),body.items().stream().map(ImageInput::value).toList());}
    @PutMapping("/characters/{id}/audio") public RevisionMediaView characterAudio(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody CharacterAudio body){
        return service.characterAudio(actor(jwt),id,body.expectedRevisionNo(),body.items().stream().map(AudioInput::value).toList());}
    @PutMapping("/characters/{id}/stroke-data") public RevisionMediaView characterStroke(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody CharacterStroke body){
        return service.characterStroke(actor(jwt),id,body.expectedRevisionNo(),body.items().stream().map(StrokeInput::value).toList());}
    @GetMapping("/levels/{id}/media-coverage") public MediaCoverage coverage(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestParam UUID draftId){
        return service.coverage(actor(jwt),id,draftId);}
}
