package com.laoban.audit.application.port.in;
import java.util.UUID;
public interface AuditService {
    void requireAdmin(UUID actor);
    void record(UUID actor,String action,String entityType,UUID entityId,Object before,Object after,String reason);
}
