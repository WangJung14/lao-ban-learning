package com.laoban.content.api;
import com.laoban.content.application.port.in.RevisionService;
import com.laoban.content.application.model.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/words/{id}")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class RevisionController {
    private final RevisionService service;
    public RevisionController(RevisionService service){this.service=service;}
    public record Restore(@NotNull UUID draftId,@NotNull @Positive Integer revisionNo,@NotNull @Positive Integer expectedRevisionNo,@NotBlank String reason){}
    @GetMapping("/revisions") public ContentPage<RevisionView> history(@PathVariable UUID id,@RequestParam(required=false) UUID draftId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.history(id,draftId,page,size);}
    @GetMapping("/revisions/{revisionNo}") public RevisionView get(@PathVariable UUID id,@PathVariable int revisionNo,@RequestParam(required=false) UUID draftId){return service.get(id,revisionNo,draftId);}
    @GetMapping("/compare") public RevisionService.Comparison compare(@PathVariable UUID id,@RequestParam int from,@RequestParam int to){return service.compare(id,from,to);}
    @PostMapping("/restore") public WordDraft restore(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Restore body){return service.restore(UUID.fromString(jwt.getSubject()),body.draftId(),id,body.revisionNo(),body.expectedRevisionNo(),body.reason());}
}
