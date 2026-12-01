package com.laoban.content.infrastructure.persistence;
import com.laoban.content.application.port.out.TopicRepository;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.sql.*;
@Repository
public class JdbcTopicRepository implements TopicRepository {
    private final JdbcTemplate jdbc;
    public JdbcTopicRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static final String SELECT="""
        SELECT t.*,(SELECT count(*) FROM release_word_topics m WHERE m.release_id=t.release_id AND m.topic_id=t.topic_id) AS word_count
        FROM content_topic_drafts t
        """;
    private TopicDraft map(ResultSet r,int i)throws SQLException{
        return new TopicDraft(r.getObject("topic_id",UUID.class),r.getObject("level_id",UUID.class),r.getObject("release_id",UUID.class),r.getString("code"),r.getString("name"),r.getString("name_zh"),r.getString("description"),r.getInt("sort_order"),r.getBoolean("archived"),r.getLong("row_version"),r.getLong("word_count"));
    }
    @Override public ContentPage<TopicDraft> list(UUID draft,int page,int size){
        return ContentPage.of(jdbc.query(SELECT+" WHERE t.release_id=? ORDER BY t.sort_order,t.topic_id LIMIT ? OFFSET ?",this::map,draft,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*) FROM content_topic_drafts WHERE release_id=?",Long.class,draft));
    }
    @Override public Optional<TopicDraft> find(UUID draft,UUID id){return jdbc.query(SELECT+" WHERE t.release_id=? AND t.topic_id=?",this::map,draft,id).stream().findFirst();}
    @Override public void insert(UUID id,UUID level,UUID draft,TopicDraft.Details d){
        // V2 requires a stable topic row with a unique name. Its legacy name is not the editable draft name.
        try{
            jdbc.update("INSERT INTO topics(id,level_id,name,sort_order) VALUES (?,?,?,?)",id,level,"draft-"+id,d.sortOrder());
            jdbc.update("INSERT INTO content_topic_drafts(release_id,level_id,topic_id,code,name,name_zh,description,sort_order) VALUES (?,?,?,?,?,?,?,?)",draft,level,id,d.code(),d.name(),d.nameZh(),d.description(),d.sortOrder());
        }catch(DuplicateKeyException e){throw ContentException.conflict("Topic code or name already exists in draft");}
    }
    @Override public void update(UUID draft,UUID id,TopicDraft.Details d){
        try{jdbc.update("UPDATE content_topic_drafts SET code=?,name=?,name_zh=?,description=?,sort_order=?,row_version=row_version+1 WHERE release_id=? AND topic_id=?",d.code(),d.name(),d.nameZh(),d.description(),d.sortOrder(),draft,id);}
        catch(DuplicateKeyException e){throw ContentException.conflict("Topic code or name already exists in draft");}
    }
    @Override public void archive(UUID draft,UUID id){
        jdbc.update("UPDATE content_topic_drafts SET archived=true,row_version=row_version+1 WHERE release_id=? AND topic_id=?",draft,id);
    }
}
