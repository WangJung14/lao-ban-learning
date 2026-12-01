package com.laoban.audit.application.service;
import com.laoban.audit.application.port.in.AuditService;
import com.laoban.audit.application.port.out.AuditRepository;
import com.laoban.content.domain.ContentException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.UUID;
@Service
public class AuditServiceImpl implements AuditService {
    private final AuditRepository repository;
    public AuditServiceImpl(AuditRepository repository){this.repository=repository;}
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void requireAdmin(UUID actor){
        if(!repository.lockActiveAdmin(actor))throw new ContentException(ContentException.Kind.FORBIDDEN,"Active admin required");
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void record(UUID actor,String action,String entityType,UUID entityId,Object before,Object after,String reason){
        repository.append(UUID.randomUUID(),actor,action,entityType,entityId,before,after,reason);
    }
}
