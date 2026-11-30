package com.laoban.catalog.infrastructure;

import com.laoban.catalog.api.CatalogDtos.*;
import com.laoban.catalog.application.SearchNormalizer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

@Repository
@Transactional(readOnly = true)
public class CatalogReadRepository {
    private final JdbcTemplate jdbc;
    public CatalogReadRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String LEVELS = """
        SELECT l.id,l.name,l.description,l.curriculum_id,r.version,
               (SELECT count(*) FROM release_words w WHERE w.release_id=r.id) AS word_count
        FROM levels l JOIN catalog_releases r ON r.level_id=l.id AND r.status='PUBLISHED'
        """;
    private static UUID id(ResultSet r,String col) throws SQLException {return r.getObject(col,UUID.class);}
    private static Level level(ResultSet r,int i) throws SQLException {
        return new Level(id(r,"id"),r.getString("name"),r.getString("description"),id(r,"curriculum_id"),r.getLong("word_count"),r.getString("version"));
    }
    private static Word word(ResultSet r,int i) throws SQLException {
        return new Word(id(r,"word_id"),r.getString("hanzi"),r.getString("pinyin"),r.getString("meaning_vi"),id(r,"level_id"),r.getString("level_name"));
    }
    public List<Level> levels() {
        return jdbc.query(LEVELS+" ORDER BY l.sort_order,l.id",CatalogReadRepository::level);
    }
    public Optional<Level> level(UUID id) {
        return jdbc.query(LEVELS+" WHERE l.id=?",CatalogReadRepository::level,id).stream().findFirst();
    }
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Optional<List<Topic>> topics(UUID levelId) {
        if (level(levelId).isEmpty()) return Optional.empty();
        return Optional.of(jdbc.query("""
            SELECT t.id,t.level_id,t.name,count(m.word_id) AS word_count
            FROM topics t JOIN catalog_releases r ON r.level_id=t.level_id AND r.status='PUBLISHED'
            JOIN release_word_topics m ON m.release_id=r.id AND m.topic_id=t.id
            WHERE t.level_id=? GROUP BY t.id,t.level_id,t.name,t.sort_order ORDER BY t.sort_order,t.id
            """,(r,i)->new Topic(id(r,"id"),id(r,"level_id"),r.getString("name"),r.getLong("word_count")),levelId));
    }
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Page words(String keyword,UUID levelId,UUID topicId,int page,int size) {
        StringBuilder where=new StringBuilder(" WHERE true");
        List<Object> args=new ArrayList<>();
        if(levelId!=null){where.append(" AND p.level_id=?");args.add(levelId);}
        if(topicId!=null){where.append(" AND EXISTS (SELECT 1 FROM release_word_topics t WHERE t.release_id=p.release_id AND t.word_id=p.word_id AND t.topic_id=?)");args.add(topicId);}
        if(!keyword.isBlank()){
            where.append(" AND (strpos(p.search_hanzi,?)>0 OR strpos(p.search_pinyin,?)>0 OR strpos(p.search_meaning,?)>0)");
            args.add(SearchNormalizer.normalize(keyword)); args.add(SearchNormalizer.pinyin(keyword)); args.add(SearchNormalizer.normalize(keyword));
        }
        String source=" FROM published_catalog_words p"+where;
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT count(DISTINCT p.word_id)"+source,Long.class,args.toArray()));
        args.add(size);args.add((long)page*size);
        List<Word> rows=jdbc.query("SELECT * FROM (SELECT DISTINCT ON (p.word_id) p.*"+source+
            " ORDER BY p.word_id,p.level_order,p.level_id) q ORDER BY q.word_id LIMIT ? OFFSET ?",CatalogReadRepository::word,args.toArray());
        return new Page(rows,page,size,total,(total+size-1)/size);
    }
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Optional<WordDetail> detail(UUID wordId) {
        var levels=jdbc.query("SELECT level_id,level_name FROM published_catalog_words WHERE word_id=? ORDER BY level_order,level_id",
            (r,i)->new LevelRef(id(r,"level_id"),r.getString("level_name")),wordId);
        if(levels.isEmpty()) return Optional.empty();
        var topics=jdbc.query("""
            SELECT DISTINCT t.id,t.name FROM published_catalog_words p
            JOIN release_word_topics m ON m.release_id=p.release_id AND m.word_id=p.word_id
            JOIN topics t ON t.id=m.topic_id WHERE p.word_id=? ORDER BY t.name,t.id
            """,(r,i)->new TopicRef(id(r,"id"),r.getString("name")),wordId);
        return jdbc.query("SELECT * FROM published_catalog_words WHERE word_id=? ORDER BY level_order,level_id LIMIT 1",
            (r,i)->new WordDetail(wordId,r.getString("hanzi"),r.getString("pinyin"),r.getString("meaning_vi"),r.getString("meaning_en"),levels,topics),wordId).stream().findFirst();
    }
}
