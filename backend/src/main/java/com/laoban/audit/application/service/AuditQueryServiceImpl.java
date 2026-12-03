package com.laoban.audit.application.service;
import com.laoban.audit.application.port.in.AuditQueryService;
import com.laoban.audit.application.port.out.AuditRepository;
import com.laoban.audit.application.model.*;
import com.laoban.audit.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.UUID;
@Service
public class AuditQueryServiceImpl implements AuditQueryService {
    private final AuditRepository repository;
    public AuditQueryServiceImpl(AuditRepository repository){this.repository=repository;}
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public AuditPage list(AuditQuery query){return repository.list(query);}
    @Override @Transactional(readOnly=true)
    public AuditEntry get(UUID id){return repository.find(id).orElseThrow(()->new AuditException(AuditException.Kind.NOT_FOUND,"Audit record not found"));}
}
