package com.laoban.content.api;
import com.laoban.content.application.port.in.LevelService;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.LevelDraft;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/levels")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class LevelController {
    private final LevelService service;
    public LevelController(LevelService service){this.service=service;}
    public record Create(@NotNull UUID curriculumId,@NotBlank String code,@NotBlank String name,String description,@NotNull @PositiveOrZero Integer sortOrder,@PositiveOrZero Integer targetVocabularyCount){
        LevelDraft.Details details(){return new LevelDraft.Details(name,description,sortOrder,targetVocabularyCount);}
    }
    public record Update(@NotNull UUID draftId,@NotNull @Positive Long rowVersion,@NotBlank String name,String description,@NotNull @PositiveOrZero Integer sortOrder,@PositiveOrZero Integer targetVocabularyCount){
        LevelDraft.Details details(){return new LevelDraft.Details(name,description,sortOrder,targetVocabularyCount);}
    }
    public record Draft(@NotBlank String version){}
    public record Archive(@NotNull UUID draftId,@NotNull @Positive Long rowVersion){}
    private UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @GetMapping public ContentPage<LevelDraft> list(@RequestParam UUID curriculumId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(curriculumId,page,size);}
    @GetMapping("/{id}") public LevelDraft get(@PathVariable UUID id){return service.get(id);}
    @PostMapping public ResponseEntity<LevelDraft> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Create body){return ResponseEntity.status(201).body(service.create(actor(jwt),body.curriculumId(),body.code(),body.details()));}
    @PostMapping("/{id}/drafts") public ResponseEntity<LevelDraft> draft(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Draft body){return ResponseEntity.status(201).body(service.draft(actor(jwt),id,body.version()));}
    @PatchMapping("/{id}") public LevelDraft update(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Update body){return service.update(actor(jwt),id,body.draftId(),body.rowVersion(),body.details());}
    @PostMapping("/{id}/archive") public ResponseEntity<Void> archive(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Archive body){service.archive(actor(jwt),id,body.draftId(),body.rowVersion());return ResponseEntity.noContent().build();}
}
