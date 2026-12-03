package com.laoban.audit.application.port.out;
import java.util.UUID;
public interface AuditRepository {
    boolean lockActiveAdmin(UUID actor);
    void append(UUID id,UUID actor,String action,String entityType,UUID entityId,Object before,Object after,String reason,UUID correlationId);
    com.laoban.audit.application.model.AuditPage list(com.laoban.audit.domain.AuditQuery query);
    java.util.Optional<com.laoban.audit.application.model.AuditEntry> find(UUID id);
}
