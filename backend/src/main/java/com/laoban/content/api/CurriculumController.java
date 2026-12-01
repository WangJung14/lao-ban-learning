package com.laoban.content.api;
import com.laoban.content.application.port.in.CurriculumService;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.Curriculum;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController
@RequestMapping("/api/v1/admin/curriculums")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class CurriculumController {
    private final CurriculumService service;
    public CurriculumController(CurriculumService service){this.service=service;}
    public record Create(@NotBlank String code,@NotBlank String name,@NotBlank String version,String description){
        Curriculum.Details details(){return new Curriculum.Details(code,name,version,description);}
    }
    public record Update(@NotBlank String code,@NotBlank String name,@NotBlank String version,String description,@NotNull @Positive Long rowVersion){
        Curriculum.Details details(){return new Curriculum.Details(code,name,version,description);}
    }
    public record Archive(@NotNull @Positive Long rowVersion){}
    @GetMapping public ContentPage<Curriculum> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(page,size);}
    @GetMapping("/{id}") public Curriculum get(@PathVariable UUID id){return service.get(id);}
    @PostMapping public ResponseEntity<Curriculum> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Create body){
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(UUID.fromString(jwt.getSubject()),body.details()));
    }
    @PatchMapping("/{id}") public Curriculum update(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Update body){
        return service.update(UUID.fromString(jwt.getSubject()),id,body.rowVersion(),body.details());
    }
    @PostMapping("/{id}/archive") public ResponseEntity<Void> archive(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Archive body){
        service.archive(UUID.fromString(jwt.getSubject()),id,body.rowVersion());return ResponseEntity.noContent().build();
    }
}
