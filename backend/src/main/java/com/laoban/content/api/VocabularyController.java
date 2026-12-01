package com.laoban.content.api;
import com.laoban.content.application.port.in.VocabularyService;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.WordContent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping("/api/v1/admin/words")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class VocabularyController {
    private final VocabularyService service;
    public VocabularyController(VocabularyService service){this.service=service;}
    public record Write(@NotNull UUID draftId,@Positive Integer expectedRevisionNo,@NotBlank String hanzi,String traditional,
        @NotBlank String pinyin,@NotBlank String meaningVi,String meaningEn,List<WordContent.PartOfSpeech> partOfSpeech,
        List<WordContent.Example> examples,String notes,List<UUID> topicIds){
        WordContent content(){return new WordContent(hanzi,traditional,pinyin,meaningVi,meaningEn,partOfSpeech,examples,notes);}
    }
    public record Remove(@NotNull UUID draftId,@NotNull @Positive Integer expectedRevisionNo){}
    private UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @GetMapping public ContentPage<WordDraft> list(@RequestParam UUID draftId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(draftId,page,size);}
    @GetMapping("/{id}") public WordDraft get(@PathVariable UUID id,@RequestParam UUID draftId){return service.get(draftId,id);}
    @PostMapping public ResponseEntity<WordDraft> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Write body){return ResponseEntity.status(201).body(service.create(actor(jwt),body.draftId(),body.content(),body.topicIds()));}
    @PatchMapping("/{id}") public WordDraft update(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Write body){
        if(body.expectedRevisionNo()==null)throw com.laoban.content.domain.ContentException.invalid("Expected revision required");
        return service.update(actor(jwt),body.draftId(),id,body.expectedRevisionNo(),body.content(),body.topicIds());
    }
    @PostMapping("/{id}/remove-from-draft") public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Remove body){service.remove(actor(jwt),body.draftId(),id,body.expectedRevisionNo());return ResponseEntity.noContent().build();}
}
