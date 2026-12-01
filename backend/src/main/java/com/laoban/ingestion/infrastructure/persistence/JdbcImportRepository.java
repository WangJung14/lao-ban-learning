package com.laoban.ingestion.infrastructure.persistence;
import com.laoban.ingestion.application.port.out.ImportRepository;
import com.laoban.ingestion.application.model.ImportSubmission;
import com.laoban.ingestion.domain.ImportJob;
import com.laoban.content.application.model.ContentPage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.*;
import java.time.Instant;
import java.util.*;
@Repository
public class JdbcImportRepository implements ImportRepository {
    private final JdbcTemplate jdbc;
    public JdbcImportRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static Instant instant(ResultSet r,String name)throws SQLException{var ts=r.getTimestamp(name);return ts==null?null:ts.toInstant();}
    private ImportJob map(ResultSet r,int i)throws SQLException{
        return new ImportJob(r.getObject("id",UUID.class),r.getObject("actor_id",UUID.class),r.getObject("draft_id",UUID.class),
            r.getString("schema_version"),r.getString("mode"),r.getString("source_name"),r.getString("license_reference"),
            ImportJob.Status.valueOf(r.getString("status")),r.getInt("total_items"),r.getInt("valid_items"),r.getInt("invalid_items"),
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
}
