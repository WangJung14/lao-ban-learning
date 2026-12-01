package com.laoban.audit.application.port.in;
import com.laoban.audit.application.model.*;
import com.laoban.audit.domain.AuditQuery;
import java.util.UUID;
public interface AuditQueryService {
    AuditPage list(AuditQuery query);
    AuditEntry get(UUID id);
}
