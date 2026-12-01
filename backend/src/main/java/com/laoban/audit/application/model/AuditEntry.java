package com.laoban.audit.application.model;
import java.time.Instant;
import java.util.*;
public record AuditEntry(UUID id,Actor actor,String action,String entityType,UUID entityId,Map<String,Object> before,Map<String,Object> after,
    String reason,UUID correlationId,Instant createdAt){
    public record Actor(UUID userId,String username,String role){}
}
