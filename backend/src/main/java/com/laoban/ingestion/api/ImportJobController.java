package com.laoban.ingestion.api;
import com.laoban.ingestion.application.port.in.ImportJobService;
import com.laoban.ingestion.domain.ImportJob;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/imports/{id}")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class ImportJobController {
    private final ImportJobService service;
    public ImportJobController(ImportJobService service){this.service=service;}
    private UUID actor(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    @PostMapping("/apply") public ResponseEntity<ImportJob> apply(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return ResponseEntity.accepted().body(service.apply(actor(jwt),id));}
    @PostMapping("/retry") public ResponseEntity<ImportJob> retry(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return ResponseEntity.accepted().body(service.retry(actor(jwt),id));}
    @PostMapping("/cancel") public ImportJob cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.cancel(actor(jwt),id);}
}
