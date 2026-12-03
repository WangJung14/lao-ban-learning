package com.laoban.content.infrastructure.persistence;
import com.laoban.content.application.port.out.CurriculumRepository;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import java.sql.*;
import java.util.*;
@Repository
public class JdbcCurriculumRepository implements CurriculumRepository {
    private final JdbcTemplate jdbc;
    private static final String SELECT="SELECT c.*, (SELECT count(*) FROM levels l WHERE l.curriculum_id=c.id) AS level_count FROM curriculums c";
    public JdbcCurriculumRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private Curriculum map(ResultSet r,int row)throws SQLException{
        return new Curriculum(r.getObject("id",UUID.class),r.getString("code"),r.getString("name"),r.getString("version"),r.getString("description"),r.getBoolean("archived"),r.getLong("row_version"),r.getLong("level_count"));
    }
    @Override public ContentPage<Curriculum> list(int page,int size){
        return ContentPage.of(jdbc.query(SELECT+" ORDER BY c.id LIMIT ? OFFSET ?",this::map,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*) FROM curriculums",Long.class));
    }
    @Override public Optional<Curriculum> find(UUID id,boolean lock){
        return jdbc.query(SELECT+" WHERE c.id=?"+(lock?" FOR UPDATE OF c":""),this::map,id).stream().findFirst();
    }
    @Override public void insert(UUID id,Curriculum.Details d){
        try{jdbc.update("INSERT INTO curriculums(id,code,name,version,description) VALUES (?,?,?,?,?)",id,d.code(),d.name(),d.version(),d.description());}
        catch(DuplicateKeyException e){throw ContentException.conflict("Curriculum code/version or name/version already exists");}
    }
    @Override public void update(UUID id,Curriculum.Details d){
        try{jdbc.update("UPDATE curriculums SET code=?,name=?,version=?,description=?,row_version=row_version+1 WHERE id=?",d.code(),d.name(),d.version(),d.description(),id);}
        catch(DuplicateKeyException e){throw ContentException.conflict("Curriculum already exists");}
    }
    @Override public void archive(UUID id){jdbc.update("UPDATE curriculums SET archived=true,row_version=row_version+1 WHERE id=?",id);}
    @Override public boolean hasReleasedHistory(UUID id){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM levels l JOIN catalog_releases r ON r.level_id=l.id WHERE l.curriculum_id=? AND r.status<>'DRAFT')",Boolean.class,id));
    }
}
