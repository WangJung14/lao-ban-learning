package com.laoban.content.api;
import com.laoban.content.application.port.in.TopicService;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.TopicDraft;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/topics")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class TopicController {
    private final TopicService service;
    public TopicController(TopicService service){this.service=service;}
    public record Create(@NotNull UUID levelId,@NotNull UUID draftId,@NotBlank String code,@NotBlank String name,String nameZh,String description,@NotNull @PositiveOrZero Integer sortOrder){
        TopicDraft.Details details(){return new TopicDraft.Details(code,name,nameZh,description,sortOrder);}
    }
    public record Update(@NotNull UUID draftId,@NotNull @Positive Long rowVersion,@NotBlank String code,@NotBlank String name,String nameZh,String description,@NotNull @PositiveOrZero Integer sortOrder){
        TopicDraft.Details details(){return new TopicDraft.Details(code,name,nameZh,description,sortOrder);}
    }
    public record Archive(@NotNull UUID draftId,@NotNull @Positive Long rowVersion){}
    private UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @GetMapping public ContentPage<TopicDraft> list(@RequestParam UUID levelId,@RequestParam UUID draftId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(levelId,draftId,page,size);}
    @GetMapping("/{id}") public TopicDraft get(@PathVariable UUID id,@RequestParam UUID draftId){return service.get(draftId,id);}
    @PostMapping public ResponseEntity<TopicDraft> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Create body){return ResponseEntity.status(201).body(service.create(actor(jwt),body.levelId(),body.draftId(),body.details()));}
    @PatchMapping("/{id}") public TopicDraft update(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Update body){return service.update(actor(jwt),body.draftId(),id,body.rowVersion(),body.details());}
    @PostMapping("/{id}/archive") public ResponseEntity<Void> archive(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Archive body){service.archive(actor(jwt),body.draftId(),id,body.rowVersion());return ResponseEntity.noContent().build();}
}
