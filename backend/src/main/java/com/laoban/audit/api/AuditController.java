package com.laoban.audit.api;
import com.laoban.audit.application.port.in.AuditQueryService;
import com.laoban.audit.application.model.*;
import com.laoban.audit.domain.AuditQuery;
import org.springframework.web.bind.annotation.*;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.Instant;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/admin/audit-logs")
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled",havingValue="true")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
public class AuditController {
    private final AuditQueryService service;
    public AuditController(AuditQueryService service){this.service=service;}
    @GetMapping public AuditPage list(@RequestParam(required=false) UUID actorId,@RequestParam(required=false) String action,
        @RequestParam(required=false) String entityType,@RequestParam(required=false) UUID entityId,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return service.list(new AuditQuery(actorId,action,entityType,entityId,from,to,page,size));
    }
    @GetMapping("/{id}") public AuditEntry get(@PathVariable UUID id){return service.get(id);}
}
