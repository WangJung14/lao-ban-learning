package com.laoban.audit.infrastructure.persistence;
import com.laoban.audit.application.port.out.AuditRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.sql.*;
import com.laoban.audit.application.model.*;
import com.laoban.audit.domain.AuditQuery;
import com.fasterxml.jackson.core.type.TypeReference;
@Repository
public class JdbcAuditRepository implements AuditRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcAuditRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Override public boolean lockActiveAdmin(UUID actor){
        return !jdbc.query("SELECT id FROM identity_users WHERE id=? AND status='ACTIVE' AND role='ADMIN' FOR SHARE",(r,i)->r.getObject(1,UUID.class),actor).isEmpty();
    }
    @Override public void append(UUID id,UUID actor,String action,String entityType,UUID entityId,Object before,Object after,String reason,UUID correlationId){
        jdbc.update("""
            INSERT INTO content_audit_logs(id,actor_id,actor_username,action,entity_type,entity_id,before_data,after_data,reason,correlation_id)
            SELECT ?,u.id,u.username,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?,? FROM identity_users u WHERE u.id=?
            """,id,action,entityType,entityId,encode(before),encode(after),reason,correlationId,actor);
    }
    private String encode(Object value){
        if(value==null)return null;
        try{return json.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException("Audit serialization failed",e);}
    }
    private AuditEntry map(ResultSet r,int i)throws SQLException{
        return new AuditEntry(r.getObject("id",UUID.class),new AuditEntry.Actor(r.getObject("actor_id",UUID.class),r.getString("actor_username"),r.getString("authorized_role")),
            r.getString("action"),r.getString("entity_type"),r.getObject("entity_id",UUID.class),decode(r.getString("before_data")),decode(r.getString("after_data")),
            r.getString("reason"),r.getObject("correlation_id",UUID.class),r.getTimestamp("created_at").toInstant());
    }
    private Map<String,Object> decode(String value)throws SQLException{
        if(value==null)return null;
        try{return json.readValue(value,new TypeReference<Map<String,Object>>(){});}
        catch(JsonProcessingException e){throw new SQLException("Invalid stored audit snapshot",e);}
    }
    @Override public Optional<AuditEntry> find(UUID id){
        return jdbc.query("SELECT * FROM content_audit_logs WHERE id=?",this::map,id).stream().findFirst();
    }
    @Override public AuditPage list(AuditQuery q){
        StringBuilder where=new StringBuilder(" WHERE true");List<Object> args=new ArrayList<>();
        add(where,args,"actor_id=?",q.actorId());add(where,args,"action=?",q.action());add(where,args,"entity_type=?",q.entityType());add(where,args,"entity_id=?",q.entityId());
        add(where,args,"created_at>=?",q.from()==null?null:Timestamp.from(q.from()));add(where,args,"created_at<?",q.to()==null?null:Timestamp.from(q.to()));
        long count=jdbc.queryForObject("SELECT count(*) FROM content_audit_logs"+where,Long.class,args.toArray());
        args.add(q.size());args.add((long)q.page()*q.size());
        return AuditPage.of(jdbc.query("SELECT * FROM content_audit_logs"+where+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",this::map,args.toArray()),q.page(),q.size(),count);
    }
    private void add(StringBuilder where,List<Object> args,String clause,Object value){if(value!=null){where.append(" AND ").append(clause);args.add(value);}}
}
