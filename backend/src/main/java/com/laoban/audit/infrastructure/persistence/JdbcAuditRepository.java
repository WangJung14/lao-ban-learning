package com.laoban.audit.infrastructure.persistence;
import com.laoban.audit.application.port.out.AuditRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.UUID;
@Repository
public class JdbcAuditRepository implements AuditRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcAuditRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Override public boolean lockActiveAdmin(UUID actor){
        return !jdbc.query("SELECT id FROM identity_users WHERE id=? AND status='ACTIVE' AND role='ADMIN' FOR SHARE",(r,i)->r.getObject(1,UUID.class),actor).isEmpty();
    }
    @Override public void append(UUID id,UUID actor,String action,String entityType,UUID entityId,Object before,Object after,String reason){
        jdbc.update("INSERT INTO content_audit_logs(id,actor_id,action,entity_type,entity_id,before_data,after_data,reason) VALUES (?,?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?)",
            id,actor,action,entityType,entityId,encode(before),encode(after),reason);
    }
    private String encode(Object value){
        if(value==null)return null;
        try{return json.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException("Audit serialization failed",e);}
    }
}
