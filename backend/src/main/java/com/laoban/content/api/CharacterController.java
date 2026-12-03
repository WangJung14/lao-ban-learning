package com.laoban.content.api;
import com.laoban.content.application.port.in.CharacterService;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping("/api/v1/admin")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class CharacterController {
    private final CharacterService service;
    public CharacterController(CharacterService service){this.service=service;}
    public record Write(String hanzi,@Positive Integer expectedRevisionNo,String traditional,
            @NotEmpty List<CharacterContent.Reading> readings,@Positive Integer strokeCount,String radical,@NotBlank String meaningVi,String notes){
        CharacterContent content(){return new CharacterContent(traditional,readings,strokeCount,radical,meaningVi,notes);}
    }
    public record Link(@NotNull UUID characterId, @NotNull @PositiveOrZero Integer position,
            @NotBlank String reading, @Positive Integer expectedCharacterRevisionNo) {}
    public record Links(@NotNull UUID draftId,@NotNull @Positive Integer expectedRevisionNo,@NotEmpty @Size(max=100) List<@NotNull @Valid Link> characters){}
    private UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @GetMapping("/characters") public ContentPage<CharacterRevision> list(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(actor(jwt),page,size);}
    @GetMapping("/characters/lookup")
    public List<CharacterRevision> lookup(@AuthenticationPrincipal Jwt jwt, @RequestParam List<String> hanzi) {
        return service.lookup(actor(jwt), hanzi);
    }
    @GetMapping("/characters/{id}")
    public CharacterRevision get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                 @RequestParam(required = false) Integer revisionNo) {
        return revisionNo == null ? service.get(actor(jwt),id) : service.getRevision(actor(jwt), id, revisionNo);
    }
    @PostMapping("/characters") public ResponseEntity<CharacterRevision> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Write body){
        if (body.expectedRevisionNo() != null) {
            throw ContentException.invalid("Create does not accept an expected revision");
        }
        return ResponseEntity.status(201).body(service.create(actor(jwt),body.hanzi(),body.content()));
    }
    @PatchMapping("/characters/{id}") public CharacterRevision update(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Write body){
        if(body.expectedRevisionNo()==null||body.hanzi()!=null)throw ContentException.invalid("Expected revision required; hanzi is immutable");
        return service.update(actor(jwt),id,body.expectedRevisionNo(),body.content());
    }
    @PutMapping("/words/{id}/characters") public WordDraft link(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Links body){
        return service.link(actor(jwt),body.draftId(),id,body.expectedRevisionNo(),body.characters().stream().map(x->new CharacterService.Link(x.characterId(),x.position(),x.reading(),x.expectedCharacterRevisionNo())).toList());
    }
}
