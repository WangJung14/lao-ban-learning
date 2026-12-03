package com.laoban.admin.api;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

@RestController
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
@SecurityRequirement(name="bearerAuth")
public class AdminStatusController {
    // Local RBAC probe only, no business write or admin provisioning.
    @GetMapping("/api/v1/admin/status")
    public Map<String,String> status(){return Map.of("status","UP","role","ADMIN");}
}
