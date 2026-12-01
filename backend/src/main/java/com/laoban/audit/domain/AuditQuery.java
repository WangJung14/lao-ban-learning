package com.laoban.audit.domain;
import java.time.Instant;
import java.util.UUID;
public record AuditQuery(UUID actorId,String action,String entityType,UUID entityId,Instant from,Instant to,int page,int size){
    public AuditQuery{
        if(page<0||page>10000||size<1||size>100||from!=null&&to!=null&&!from.isBefore(to))
            throw new AuditException(AuditException.Kind.INVALID,"Invalid audit filters");
        if(action!=null&&!action.matches("[A-Z0-9_]{1,64}")||entityType!=null&&!entityType.matches("[A-Z0-9_]{1,32}"))
            throw new AuditException(AuditException.Kind.INVALID,"Invalid audit action or entity type");
    }
}
