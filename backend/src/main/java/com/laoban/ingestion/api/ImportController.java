package com.laoban.ingestion.api;
import com.laoban.ingestion.application.port.in.ImportService;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.ingestion.application.model.SourceMapping;
import java.util.List;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.ContentException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/imports")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class ImportController {
    private static final int MAX_BYTES=5*1024*1024;
    private final ImportService service;
    public ImportController(ImportService service){this.service=service;}
    // Documentation-only envelope; actual input is read with a hard byte limit.
    public record Source(String name,String licenseReference){}
    public record Envelope(String schemaVersion,UUID draftId,String mode,Source source,java.util.List<java.util.Map<String,Object>> items){}
    @io.swagger.v3.oas.annotations.Operation(requestBody=@io.swagger.v3.oas.annotations.parameters.RequestBody(required=true,
        content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/json",schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=Envelope.class))))
    @PostMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ImportJob> submit(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") UUID key,HttpServletRequest request)throws IOException{
        if(request.getContentLengthLong()>MAX_BYTES)throw ContentException.invalid("Import payload too large");
        byte[] payload=request.getInputStream().readNBytes(MAX_BYTES+1);
        if(payload.length>MAX_BYTES)throw ContentException.invalid("Import payload too large");
        return ResponseEntity.accepted().body(service.submit(UUID.fromString(jwt.getSubject()),key,payload));
    }
    @GetMapping("/source-mappings")
    public SourceMapping sourceMapping(@AuthenticationPrincipal Jwt jwt,
                                       @RequestParam String sourceName,
                                       @RequestParam String sourceId) {
        return service.sourceMapping(UUID.fromString(jwt.getSubject()), sourceName, sourceId);
    }

    @GetMapping("/{id}/mappings")
    public List<SourceMapping> sourceMappings(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.sourceMappings(UUID.fromString(jwt.getSubject()), id);
    }

    @GetMapping public ContentPage<ImportJob> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(page,size);}
    @GetMapping("/{id}") public ImportJob get(@PathVariable UUID id){return service.get(id);}
}
