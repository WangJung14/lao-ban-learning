package com.laoban.ingestion.infrastructure.persistence;
import com.laoban.ingestion.application.port.out.ImportRepository;
import com.laoban.ingestion.application.model.ImportSubmission;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.model.ContentPage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.laoban.ingestion.application.model.ImportRowReport;
import com.laoban.ingestion.domain.ImportDiagnostic;
import java.time.Instant;
import java.util.*;
@Repository
public class JdbcImportRepository implements ImportRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcImportRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private static Instant instant(ResultSet r,String name)throws SQLException{var ts=r.getTimestamp(name);return ts==null?null:ts.toInstant();}
    private ImportJob map(ResultSet r,int i)throws SQLException{
        return new ImportJob(r.getObject("id",UUID.class),r.getObject("actor_id",UUID.class),r.getObject("apply_actor_id",UUID.class),r.getObject("draft_id",UUID.class),
            r.getString("schema_version"),r.getString("mode"),r.getString("source_name"),r.getString("license_reference"),
            ImportJob.Status.valueOf(r.getString("status")),r.getInt("total_items"),r.getInt("valid_items"),r.getInt("invalid_items"),r.getInt("warning_items"),
            r.getInt("committed_items"),r.getObject("validated_draft_version",Long.class),r.getInt("attempt"),r.getString("last_error"),
            instant(r,"created_at"),instant(r,"started_at"),instant(r,"completed_at"));
    }
    @Override public Optional<Existing> byKey(UUID actor,UUID key){
        return jdbc.query("SELECT * FROM content_import_jobs WHERE actor_id=? AND idempotency_key=?",(r,i)->new Existing(map(r,i),r.getString("payload_hash")),actor,key).stream().findFirst();
    }
    @Override public boolean insert(UUID id,UUID actor,UUID key,String hash,ImportSubmission s){
        return jdbc.update("""
            INSERT INTO content_import_jobs(id,actor_id,idempotency_key,payload_hash,draft_id,schema_version,mode,source_name,license_reference,status,total_items)
            VALUES (?,?,?,?,?,?,?,?,?,'RECEIVED',?) ON CONFLICT(actor_id,idempotency_key) DO NOTHING
            """,id,actor,key,hash,s.draftId(),s.schemaVersion(),s.mode(),s.sourceName(),s.licenseReference(),s.rawItems().size())==1;
    }
    @Override public void stage(UUID id,List<String> items){
        List<Object[]> rows=new ArrayList<>();int row=1;for(String item:items)rows.add(new Object[]{id,row++,item});
        jdbc.batchUpdate("INSERT INTO content_import_items(job_id,row_number,raw_data) VALUES (?,?,CAST(? AS jsonb))",rows);
    }
    @Override public Optional<ImportJob> find(UUID id,boolean lock){return jdbc.query("SELECT * FROM content_import_jobs WHERE id=?"+(lock?" FOR UPDATE":""),this::map,id).stream().findFirst();}
    @Override public ContentPage<ImportJob> list(int page,int size){
        return ContentPage.of(jdbc.query("SELECT * FROM content_import_jobs ORDER BY created_at DESC,id LIMIT ? OFFSET ?",this::map,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*) FROM content_import_jobs",Long.class));
    }
    @Override public List<StagedRow> items(UUID job){return jdbc.query("SELECT row_number,raw_data::text FROM content_import_items WHERE job_id=? ORDER BY row_number",(r,i)->new StagedRow(r.getInt(1),r.getString(2)),job);}
    @Override public void storeDiagnostics(UUID job,ImportRowReport report){
        jdbc.update("UPDATE content_import_items SET errors=CAST(? AS jsonb),warnings=CAST(? AS jsonb) WHERE job_id=? AND row_number=?",
            encode(report.errors()),encode(report.warnings()),job,report.row());
    }
    @Override public void finishValidation(UUID job,long version,int valid,int invalid,int warnings){
        jdbc.update("UPDATE content_import_jobs SET status=?,validated_draft_version=?,valid_items=?,invalid_items=?,warning_items=? WHERE id=?",
            invalid==0?"VALIDATED":"VALIDATION_FAILED",version,valid,invalid,warnings,job);
    }
    @Override public ContentPage<ImportRowReport> diagnostics(UUID job,int page,int size){
        String where=" WHERE job_id=? AND (errors<>'[]'::jsonb OR warnings<>'[]'::jsonb)";
        var rows=jdbc.query("SELECT row_number,errors,warnings FROM content_import_items"+where+" ORDER BY row_number LIMIT ? OFFSET ?",
            (r,i)->new ImportRowReport(r.getInt(1),decode(r.getString(2)),decode(r.getString(3))),job,size,(long)page*size);
        return ContentPage.of(rows,page,size,jdbc.queryForObject("SELECT count(*) FROM content_import_items"+where,Long.class,job));
    }
    private String encode(Object value){
        try{return json.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException("Cannot encode import diagnostics",e);}
    }
    private List<ImportDiagnostic> decode(String value)throws SQLException{
        try{return json.readValue(value,new TypeReference<List<ImportDiagnostic>>(){});}
        catch(JsonProcessingException e){throw new SQLException("Invalid persisted import diagnostics",e);}
    }
    @Override public void queue(UUID job,UUID actor){
        jdbc.update("UPDATE content_import_jobs SET status='QUEUED',apply_actor_id=?,last_error=NULL,started_at=NULL,completed_at=NULL WHERE id=?",actor,job);
    }
    @Override public void cancel(UUID job){jdbc.update("UPDATE content_import_jobs SET status='CANCELLED',completed_at=now() WHERE id=?",job);}
    @Override public Optional<UUID> lockNext(){
        return jdbc.query("""
            SELECT id FROM content_import_jobs WHERE attempt<3 AND
            (status='QUEUED' OR (status='PROCESSING' AND lease_until<=now()))
            ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
            """,(r,i)->r.getObject(1,UUID.class)).stream().findFirst();
    }
    @Override public Optional<UUID> lockExhausted(){
        return jdbc.query("""
            SELECT id FROM content_import_jobs WHERE status='PROCESSING' AND lease_until<=now() AND attempt>=3
            ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
            """,(r,i)->r.getObject(1,UUID.class)).stream().findFirst();
    }
    @Override public void claim(UUID job,UUID claim){
        jdbc.update("UPDATE content_import_jobs SET status='PROCESSING',claim_id=?,lease_until=now()+interval '2 minutes',attempt=attempt+1,started_at=now(),completed_at=NULL WHERE id=?",claim,job);
    }
    @Override public Optional<ImportJob> lockClaim(UUID job,UUID claim,boolean live){
        return jdbc.query("SELECT * FROM content_import_jobs WHERE id=? AND status='PROCESSING' AND claim_id=?"+(live?" AND lease_until>now()":"")+" FOR UPDATE",this::map,job,claim).stream().findFirst();
    }
    @Override public void complete(UUID job){
        jdbc.update("UPDATE content_import_jobs SET status='COMPLETED',committed_items=total_items,completed_at=now(),claim_id=NULL,lease_until=NULL,last_error=NULL WHERE id=?",job);
    }
    @Override public void fail(UUID job,String reason){
        jdbc.update("UPDATE content_import_jobs SET status='FAILED',committed_items=0,completed_at=now(),claim_id=NULL,lease_until=NULL,last_error=? WHERE id=?",reason,job);
    }
}
