package com.laoban.ingestion.api;
import com.laoban.ingestion.application.port.in.ImportValidationService;
import com.laoban.ingestion.application.model.ImportRowReport;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.model.ContentPage;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/imports/{id}")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class ImportValidationController {
    private final ImportValidationService service;
    public ImportValidationController(ImportValidationService service){this.service=service;}
    @PostMapping("/validate") public ImportJob validate(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.validate(UUID.fromString(jwt.getSubject()),id);}
    @GetMapping("/errors") public ContentPage<ImportRowReport> diagnostics(@PathVariable UUID id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.diagnostics(id,page,size);}
}
