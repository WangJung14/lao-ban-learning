package com.laoban.audit.application.service;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.audit.application.port.out.AuditRepository;
import com.laoban.audit.domain.AuditException;
import com.laoban.audit.application.port.out.AuditCorrelation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.UUID;
@Service
public class AuditServiceImpl implements AuditService {
    private final AuditRepository repository;
    private final AuditCorrelation correlation;
    public AuditServiceImpl(AuditRepository repository,AuditCorrelation correlation){this.repository=repository;this.correlation=correlation;}
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void requireAdmin(UUID actor){
        if(!repository.lockActiveAdmin(actor))throw new AuditException(AuditException.Kind.FORBIDDEN,"Active admin required");
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void record(UUID actor,String action,String entityType,UUID entityId,Object before,Object after,String reason){
        repository.append(UUID.randomUUID(),actor,action,entityType,entityId,before,after,reason,correlation.current());
    }
}
