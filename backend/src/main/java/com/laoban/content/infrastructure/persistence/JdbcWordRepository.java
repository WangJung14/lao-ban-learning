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
    private record RevisionKey(UUID word,int revision){}
    private record ExampleRow(RevisionKey key,WordContent.Example example){}
    private Row row(ResultSet r,int i)throws SQLException{
        var parts=Arrays.stream((String[])r.getArray("part_of_speech").getArray()).map(WordContent.PartOfSpeech::valueOf).toList();
        return new Row(r.getObject("word_id",UUID.class),r.getInt("revision_no"),r.getString("hanzi"),r.getString("traditional"),
            r.getString("pinyin"),r.getString("meaning_vi"),r.getString("meaning_en"),parts,r.getString("notes"),r.getTimestamp("created_at").toInstant(),r.getObject("created_by",UUID.class));
    }
    private static String tuplePlaceholders(int count,int columns){
        String tuple="("+String.join(",",Collections.nCopies(columns,"?"))+")";
        return String.join(",",Collections.nCopies(count,tuple));
    }
    private Map<RevisionKey,List<WordContent.Example>> examples(List<Row> rows){
        if(rows.isEmpty())return Map.of();
        var args=new ArrayList<Object>();
        rows.forEach(r->{args.add(r.word());args.add(r.revision());});
        String sql="SELECT word_id,revision_no,hanzi,pinyin,meaning_vi,meaning_en FROM word_revision_examples WHERE (word_id,revision_no) IN ("
            +tuplePlaceholders(rows.size(),2)+") ORDER BY word_id,revision_no,position";
        return jdbc.query(sql,(r,i)->new ExampleRow(new RevisionKey(r.getObject("word_id",UUID.class),r.getInt("revision_no")),
                new WordContent.Example(r.getString("hanzi"),r.getString("pinyin"),r.getString("meaning_vi"),r.getString("meaning_en"))),args.toArray())
            .stream().collect(java.util.stream.Collectors.groupingBy(ExampleRow::key,
                java.util.stream.Collectors.mapping(ExampleRow::example,java.util.stream.Collectors.toList())));
    }
    private Map<UUID,List<UUID>> topics(UUID draft,List<Row> rows){
        if(rows.isEmpty())return Map.of();
        var args=new ArrayList<Object>();args.add(draft);rows.forEach(r->args.add(r.word()));
        String sql="SELECT word_id,topic_id FROM release_word_topics WHERE release_id=? AND word_id IN ("
            +String.join(",",Collections.nCopies(rows.size(),"?"))+") ORDER BY word_id,topic_id";
        return jdbc.query(sql,(r,i)->Map.entry(r.getObject("word_id",UUID.class),r.getObject("topic_id",UUID.class)),args.toArray())
            .stream().collect(java.util.stream.Collectors.groupingBy(Map.Entry::getKey,
                java.util.stream.Collectors.mapping(Map.Entry::getValue,java.util.stream.Collectors.toList())));
    }
    private Map<RevisionKey,List<WordCharacterLink>> characterLinks(List<Row> rows){
        if(rows.isEmpty())return Map.of();
        var args=new ArrayList<Object>();rows.forEach(r->{args.add(r.word());args.add(r.revision());});
        String sql="SELECT word_id,revision_no,character_id,character_revision_no,position,reading FROM word_character_links WHERE (word_id,revision_no) IN ("
            +tuplePlaceholders(rows.size(),2)+") ORDER BY word_id,revision_no,position";
        return jdbc.query(sql,(r,i)->Map.entry(new RevisionKey(r.getObject("word_id",UUID.class),r.getInt("revision_no")),
                new WordCharacterLink(r.getObject("character_id",UUID.class),r.getInt("character_revision_no"),r.getInt("position"),r.getString("reading"))),args.toArray())
            .stream().collect(java.util.stream.Collectors.groupingBy(Map.Entry::getKey,
                java.util.stream.Collectors.mapping(Map.Entry::getValue,java.util.stream.Collectors.toList())));
    }
    private List<WordRevision> revisions(List<Row> rows){
        var examples=examples(rows);
        return rows.stream().map(r->{
            var contentExamples=examples.getOrDefault(new RevisionKey(r.word(),r.revision()),List.of());
            return new WordRevision(r.word(),r.revision(),new WordContent(r.hanzi(),r.traditional(),r.pinyin(),r.vi(),r.en(),r.parts(),contentExamples,r.notes()),r.created(),r.actor());
        }).toList();
    }
    private List<WordDraft> views(UUID draft,List<Row> rows){
        var revisions=revisions(rows);
        var topics=topics(draft,rows);
        var links=characterLinks(rows);
        return java.util.stream.IntStream.range(0,rows.size()).mapToObj(index->{
            var row=rows.get(index);var key=new RevisionKey(row.word(),row.revision());
            return WordDraft.of(draft,revisions.get(index),topics.getOrDefault(row.word(),List.of()),links.getOrDefault(key,List.of()));
        }).toList();
    }
    @Override public ContentPage<WordDraft> list(UUID draft,int page,int size){
        var rows=jdbc.query(SELECT+" ORDER BY w.word_id LIMIT ? OFFSET ?",this::row,draft,size,(long)page*size);
        return ContentPage.of(views(draft,rows),page,size,jdbc.queryForObject("SELECT count(*) FROM release_words WHERE release_id=?",Long.class,draft));
    }
    @Override public Optional<WordDraft> find(UUID draft,UUID word){
        var rows=jdbc.query(SELECT+" AND w.word_id=?",this::row,draft,word);
        return views(draft,rows).stream().findFirst();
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
    @Override public Map<Integer,List<WordCharacterLink>> characterLinks(UUID word,List<Integer> revisions){
        if(revisions.isEmpty())return Map.of();
        String sql="SELECT revision_no,character_id,character_revision_no,position,reading FROM word_character_links WHERE word_id=? AND revision_no IN ("
            +String.join(",",Collections.nCopies(revisions.size(),"?"))+") ORDER BY revision_no,position";
        var args=new ArrayList<Object>();args.add(word);args.addAll(revisions);
        return jdbc.query(sql,(r,i)->Map.entry(r.getInt("revision_no"),
                new WordCharacterLink(r.getObject("character_id",UUID.class),r.getInt("character_revision_no"),r.getInt("position"),r.getString("reading"))),args.toArray())
            .stream().collect(java.util.stream.Collectors.groupingBy(Map.Entry::getKey,
                java.util.stream.Collectors.mapping(Map.Entry::getValue,java.util.stream.Collectors.toList())));
    }
    @Override public Optional<Integer> currentRevision(UUID draft,UUID word){
        return jdbc.query("SELECT revision_no FROM release_words WHERE release_id=? AND word_id=?",
            (r,i)->r.getInt(1),draft,word).stream().findFirst();
    }
    @Override public Optional<WordRevision> revision(UUID word,int number){
        var rows=jdbc.query("SELECT * FROM word_revisions WHERE word_id=? AND revision_no=?",this::row,word,number);
        return revisions(rows).stream().findFirst();
    }
    @Override public ContentPage<WordRevision> history(UUID word,int page,int size){
        var rows=jdbc.query("SELECT * FROM word_revisions WHERE word_id=? ORDER BY revision_no DESC LIMIT ? OFFSET ?",this::row,word,size,(long)page*size);
        return ContentPage.of(revisions(rows),page,size,jdbc.queryForObject("SELECT count(*) FROM word_revisions WHERE word_id=?",Long.class,word));
    }
    @Override public boolean exists(UUID word){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM words WHERE id=?)",Boolean.class,word));}
    @Override public boolean published(UUID word,int number){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM release_words w JOIN catalog_releases r ON r.id=w.release_id WHERE w.word_id=? AND w.revision_no=? AND r.status='PUBLISHED')",Boolean.class,word,number));
    }
    @Override public Set<Integer> publishedRevisions(UUID word,List<Integer> revisions){
        if(revisions.isEmpty())return Set.of();
        String sql="SELECT DISTINCT w.revision_no FROM release_words w JOIN catalog_releases r ON r.id=w.release_id "
            +"WHERE w.word_id=? AND w.revision_no IN ("+String.join(",",Collections.nCopies(revisions.size(),"?"))+") AND r.status='PUBLISHED'";
        var args=new ArrayList<Object>();args.add(word);args.addAll(revisions);
        return new HashSet<>(jdbc.query(sql,(r,i)->r.getInt(1),args.toArray()));
    }
}
