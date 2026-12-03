package com.laoban.content.infrastructure.persistence;
import com.laoban.content.application.port.out.CharacterRepository;
import com.laoban.content.application.model.ContentPage;
import com.laoban.content.domain.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.sql.*;
@Repository
public class JdbcCharacterRepository implements CharacterRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcCharacterRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private static final String SELECT="""
        SELECT c.id,c.hanzi,r.* FROM characters c JOIN LATERAL
        (SELECT * FROM character_revisions WHERE character_id=c.id ORDER BY revision_no DESC LIMIT 1) r ON true
        """;
    private CharacterRevision map(ResultSet r,int i)throws SQLException{
        try{
            List<CharacterContent.Reading> readings=json.readValue(r.getString("readings"),new TypeReference<List<CharacterContent.Reading>>(){});
            return new CharacterRevision(r.getObject("id",UUID.class),r.getInt("revision_no"),r.getString("hanzi"),r.getString("traditional"),readings,
                r.getObject("stroke_count",Integer.class),r.getString("radical"),r.getString("meaning_vi"),r.getString("notes"));
        }catch(JsonProcessingException e){throw new SQLException("Invalid stored readings",e);}
    }
    @Override public ContentPage<CharacterRevision> list(int page,int size){
        return ContentPage.of(jdbc.query(SELECT+" ORDER BY c.id LIMIT ? OFFSET ?",this::map,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*) FROM characters",Long.class));
    }
    @Override
    public List<CharacterRevision> lookup(List<String> hanzi) {
        String placeholders = String.join(",", Collections.nCopies(hanzi.size(), "?"));
        return jdbc.query(SELECT + " WHERE c.hanzi IN (" + placeholders + ") ORDER BY c.hanzi",
            this::map, hanzi.toArray());
    }
    @Override public Optional<CharacterRevision> latest(UUID id,boolean lock){
        if(lock&&jdbc.query("SELECT id FROM characters WHERE id=? FOR UPDATE",(r,i)->r.getObject(1,UUID.class),id).isEmpty())return Optional.empty();
        return jdbc.query(SELECT+" WHERE c.id=?",this::map,id).stream().findFirst();
    }
    @Override
    public Optional<CharacterRevision> revision(UUID id, int revisionNo) {
        return jdbc.query("""
            SELECT c.id,c.hanzi,r.* FROM characters c JOIN character_revisions r ON r.character_id=c.id
            WHERE c.id=? AND r.revision_no=?
            """, this::map, id, revisionNo).stream().findFirst();
    }
    @Override public void insert(UUID id,String hanzi){
        try{jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?,?)",id,hanzi);}
        catch(DuplicateKeyException e){throw ContentException.conflict("Character already exists");}
    }
    @Override public void append(UUID id,int revision,CharacterContent c,UUID actor){
        try{
            jdbc.update("INSERT INTO character_revisions(character_id,revision_no,traditional,readings,stroke_count,radical,meaning_vi,notes,created_by) VALUES (?,?,?,CAST(? AS jsonb),?,?,?,?,?)",
                id,revision,c.traditional(),json.writeValueAsString(c.readings()),c.strokeCount(),c.radical(),c.meaningVi(),c.notes(),actor);
        }catch(JsonProcessingException e){throw new IllegalStateException("Cannot encode character readings",e);}
    }
}
