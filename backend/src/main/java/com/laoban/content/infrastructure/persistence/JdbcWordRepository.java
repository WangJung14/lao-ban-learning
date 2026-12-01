package com.laoban.content.infrastructure.persistence;
import com.laoban.content.application.port.out.WordRepository;
import com.laoban.content.application.model.*;
import com.laoban.content.domain.*;
import com.laoban.catalog.domain.SearchNormalizer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.sql.*;
@Repository
public class JdbcWordRepository implements WordRepository {
    private final JdbcTemplate jdbc;
    public JdbcWordRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static final String SELECT="""
        SELECT w.* FROM release_words rw JOIN word_revisions w ON w.word_id=rw.word_id AND w.revision_no=rw.revision_no
        WHERE rw.release_id=?
        """;
    private record Row(UUID word,int revision,String hanzi,String traditional,String pinyin,String vi,String en,
                       List<WordContent.PartOfSpeech> parts,String notes,java.time.Instant created,UUID actor){}
    private Row row(ResultSet r,int i)throws SQLException{
        var parts=Arrays.stream((String[])r.getArray("part_of_speech").getArray()).map(WordContent.PartOfSpeech::valueOf).toList();
        return new Row(r.getObject("word_id",UUID.class),r.getInt("revision_no"),r.getString("hanzi"),r.getString("traditional"),
            r.getString("pinyin"),r.getString("meaning_vi"),r.getString("meaning_en"),parts,r.getString("notes"),r.getTimestamp("created_at").toInstant(),r.getObject("created_by",UUID.class));
    }
    private WordRevision revision(Row r){
        var examples=jdbc.query("SELECT hanzi,pinyin,meaning_vi,meaning_en FROM word_revision_examples WHERE word_id=? AND revision_no=? ORDER BY position",
            (x,i)->new WordContent.Example(x.getString(1),x.getString(2),x.getString(3),x.getString(4)),r.word(),r.revision());
        return new WordRevision(r.word(),r.revision(),new WordContent(r.hanzi(),r.traditional(),r.pinyin(),r.vi(),r.en(),r.parts(),examples,r.notes()),r.created(),r.actor());
    }
    private WordDraft view(UUID draft,Row r){
        var topics=jdbc.query("SELECT topic_id FROM release_word_topics WHERE release_id=? AND word_id=? ORDER BY topic_id",(x,i)->x.getObject(1,UUID.class),draft,r.word());
        return WordDraft.of(draft,revision(r),topics,characterLinks(r.word(),r.revision()));
    }
    @Override public ContentPage<WordDraft> list(UUID draft,int page,int size){
        var rows=jdbc.query(SELECT+" ORDER BY w.word_id LIMIT ? OFFSET ?",this::row,draft,size,(long)page*size);
        return ContentPage.of(rows.stream().map(r->view(draft,r)).toList(),page,size,jdbc.queryForObject("SELECT count(*) FROM release_words WHERE release_id=?",Long.class,draft));
    }
    @Override public Optional<WordDraft> find(UUID draft,UUID word){
        return jdbc.query(SELECT+" AND w.word_id=?",this::row,draft,word).stream().findFirst().map(r->view(draft,r));
    }
    @Override public boolean duplicate(UUID draft,WordContent c,UUID except){
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM release_words rw JOIN word_revisions w ON w.word_id=rw.word_id AND w.revision_no=rw.revision_no
            WHERE rw.release_id=? AND (?::uuid IS NULL OR w.word_id<>?) AND w.hanzi=?
            AND regexp_replace(lower(w.pinyin),'[[:space:]]+','','g')=? AND lower(w.meaning_vi)=?)
            """,Boolean.class,draft,except,except,c.hanzi(),c.pinyin().toLowerCase(Locale.ROOT).replaceAll("\\s+",""),c.meaningVi().toLowerCase(Locale.ROOT)));
    }
    @Override public boolean similar(UUID draft,String hanzi){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM release_words rw JOIN word_revisions w ON w.word_id=rw.word_id AND w.revision_no=rw.revision_no WHERE rw.release_id=? AND w.hanzi=?)",Boolean.class,draft,hanzi));
    }
    @Override public void createWord(UUID word){jdbc.update("INSERT INTO words(id) VALUES (?)",word);}
    @Override public int append(UUID word,WordContent c,UUID actor){
        // Serialize all revisions of a stable word, even if another draft contains it.
        jdbc.queryForObject("SELECT id FROM words WHERE id=? FOR UPDATE",UUID.class,word);
        int next=jdbc.queryForObject("SELECT coalesce(max(revision_no),0)+1 FROM word_revisions WHERE word_id=?",Integer.class,word);
        String parts=String.join(",",c.partOfSpeech().stream().map(Enum::name).toList());
        jdbc.update("""
            INSERT INTO word_revisions(word_id,revision_no,hanzi,traditional,pinyin,meaning_vi,meaning_en,notes,part_of_speech,search_hanzi,search_pinyin,search_meaning,created_by)
            VALUES (?,?,?,?,?,?,?,?,string_to_array(?,','),?,?,?,?)
            """,word,next,c.hanzi(),c.traditional(),c.pinyin(),c.meaningVi(),c.meaningEn(),c.notes(),parts,SearchNormalizer.normalize(c.hanzi()),SearchNormalizer.pinyin(c.pinyin()),SearchNormalizer.normalize(c.meaningVi()),actor);
        int pos=0;for(var e:c.examples()){
            jdbc.update("INSERT INTO word_revision_examples(word_id,revision_no,position,hanzi,pinyin,meaning_vi,meaning_en) VALUES (?,?,?,?,?,?,?)",
                word,next,pos++,e.hanzi(),e.pinyin(),e.meaningVi(),e.meaningEn());
        }
        return next;
    }
    @Override public void attach(UUID draft,UUID word,int revision){
        jdbc.update("INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,?) ON CONFLICT(release_id,word_id) DO UPDATE SET revision_no=excluded.revision_no",draft,word,revision);
    }
    @Override public void replaceTopics(UUID draft,UUID level,UUID word,List<UUID> topics){
        jdbc.update("DELETE FROM release_word_topics WHERE release_id=? AND word_id=?",draft,word);
        for(UUID topic:topics)jdbc.update("INSERT INTO release_word_topics(release_id,level_id,word_id,topic_id) VALUES (?,?,?,?)",draft,level,word,topic);
    }
    @Override public void remove(UUID draft,UUID word){
        jdbc.update("DELETE FROM release_word_topics WHERE release_id=? AND word_id=?",draft,word);
        jdbc.update("DELETE FROM release_words WHERE release_id=? AND word_id=?",draft,word);
    }
    @Override public void insertCharacterLinks(UUID word,int revision,List<WordCharacterLink> links){
        for(var link:links)jdbc.update("INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading) VALUES (?,?,?,?,?,?)",
            word,revision,link.position(),link.characterId(),link.characterRevisionNo(),link.reading());
    }
    @Override public List<WordCharacterLink> characterLinks(UUID word,int revision){
        return jdbc.query("SELECT character_id,character_revision_no,position,reading FROM word_character_links WHERE word_id=? AND revision_no=? ORDER BY position",
            (r,i)->new WordCharacterLink(r.getObject(1,UUID.class),r.getInt(2),r.getInt(3),r.getString(4)),word,revision);
    }
    @Override public Optional<WordRevision> revision(UUID word,int number){
        return jdbc.query("SELECT * FROM word_revisions WHERE word_id=? AND revision_no=?",this::row,word,number).stream().findFirst().map(this::revision);
    }
    @Override public ContentPage<WordRevision> history(UUID word,int page,int size){
        var rows=jdbc.query("SELECT * FROM word_revisions WHERE word_id=? ORDER BY revision_no DESC LIMIT ? OFFSET ?",this::row,word,size,(long)page*size);
        return ContentPage.of(rows.stream().map(this::revision).toList(),page,size,jdbc.queryForObject("SELECT count(*) FROM word_revisions WHERE word_id=?",Long.class,word));
    }
    @Override public boolean exists(UUID word){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM words WHERE id=?)",Boolean.class,word));}
    @Override public boolean published(UUID word,int number){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM release_words w JOIN catalog_releases r ON r.id=w.release_id WHERE w.word_id=? AND w.revision_no=? AND r.status='PUBLISHED')",Boolean.class,word,number));
    }
}
