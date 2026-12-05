package com.laoban.catalog.infrastructure.persistence;

import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.append;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.id;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.optional;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.word;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.application.model.CatalogDtos.Example;
import com.laoban.catalog.application.model.CatalogDtos.Level;
import com.laoban.catalog.application.model.CatalogDtos.LevelRef;
import com.laoban.catalog.application.model.CatalogDtos.Page;
import com.laoban.catalog.application.model.CatalogDtos.Topic;
import com.laoban.catalog.application.model.CatalogDtos.TopicRef;
import com.laoban.catalog.application.model.CatalogDtos.Word;
import com.laoban.catalog.application.model.CatalogDtos.WordCharacterLink;
import com.laoban.catalog.application.model.CatalogDtos.WordDetail;
import com.laoban.catalog.application.port.out.CatalogRepository;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.infrastructure.persistence.JdbcRankedSearch.Hit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCatalogRepository implements CatalogRepository {
    private final JdbcTemplate jdbc;
    private final CatalogReadSupport support;
    private final JdbcDictionaryRepository router;

    @Autowired
    public JdbcCatalogRepository(JdbcTemplate jdbc, ObjectMapper json, JdbcDictionaryRepository router) {
        this.jdbc = jdbc;
        this.support = new CatalogReadSupport(jdbc, json);
        this.router = router;
    }

    public JdbcCatalogRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this(jdbc,json,new JdbcDictionaryRepository(jdbc,json));
    }

    public JdbcCatalogRepository(JdbcTemplate jdbc) {
        this(jdbc, new ObjectMapper());
    }

    private static final String LEVELS =
            """
            SELECT l.level_id AS id,l.name,l.description,l.curriculum_id,l.version,l.release_id,
                (SELECT count(*) FROM release_words w WHERE w.release_id=l.release_id) AS word_count
            FROM visible_catalog_levels l
            """;

    private Level mapLevel(ResultSet r, int i) throws SQLException {
        return new Level(
                id(r, "id"),
                r.getString("name"),
                r.getString("description"),
                id(r, "curriculum_id"),
                r.getLong("word_count"),
                r.getString("version"),
                id(r, "release_id"));
    }

    public List<Level> levels() {
        return jdbc.query(LEVELS + " ORDER BY l.sort_order,l.level_id", this::mapLevel);
    }

    public Optional<Level> level(UUID id) {
        return jdbc.query(LEVELS + " WHERE l.level_id=?", this::mapLevel, id).stream().findFirst();
    }

    public Optional<List<Topic>> topics(UUID levelId) {
        if (level(levelId).isEmpty()) return Optional.empty();
        return Optional.of(
                jdbc.query(
                        """
SELECT t.id,t.level_id,t.release_id,t.name,count(m.word_id) AS word_count
FROM visible_catalog_topics t LEFT JOIN release_word_topics m ON m.release_id=t.release_id AND m.topic_id=t.id
WHERE t.level_id=? GROUP BY t.id,t.level_id,t.release_id,t.name,t.sort_order ORDER BY t.sort_order,t.id
""",
                        (r, i) ->
                                new Topic(
                                        id(r, "id"),
                                        id(r, "level_id"),
                                        r.getString("name"),
                                        r.getLong("word_count"),
                                        id(r, "release_id")),
                        levelId));
    }

    private static final String WORDS =
            """
            SELECT p.*,v.version AS release_version,w.traditional,w.notes,w.part_of_speech
            FROM visible_catalog_words p JOIN visible_catalog_levels v ON v.release_id=p.release_id
            JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
            """;

    public Page words(CatalogSearch q) {
        if (q.keyword().isBlank()) return router.sql(() -> browseWords(q));
        var rows = router.ranked(q, "WORD");
        return new Page(rows.items().stream().map(Hit::word).toList(),q.page(),q.size(),rows.total(),
                (rows.total()+q.size()-1L)/q.size());
    }

    private Page browseWords(CatalogSearch q) {
            support.requireScope(q.releaseId());
            var f = support.filter(q, false);
            long total =
                    Objects.requireNonNull(
                            jdbc.queryForObject(
                                    "SELECT count(DISTINCT p.word_id) FROM visible_catalog_words p"
                                            + f.sql(),
                                    Long.class,
                                    f.args().toArray()));
            var rows =
                    jdbc.query(
                            "SELECT DISTINCT ON (p.word_id) p.*,v.version AS release_version FROM"
                                    + " visible_catalog_words p JOIN visible_catalog_levels v ON"
                                    + " v.release_id=p.release_id"
                                    + f.sql()
                                    + " ORDER BY p.word_id,p.level_order,p.level_id LIMIT ? OFFSET"
                                    + " ?",
                            (r, i) -> word(r),
                            append(
                                    new ArrayList<>(f.args()),
                                    q.size(),
                                    (long) q.page() * q.size()));
            return new Page(rows, q.page(), q.size(), total, (total + q.size() - 1) / q.size());
    }

    private record WordBase(
            Word word, String traditional, String meaningEn, String notes, List<String> pos) {}

    private WordBase base(ResultSet r) throws SQLException {
        var arr = r.getArray("part_of_speech");
        List<String> pos = arr == null ? List.of() : Arrays.asList((String[]) arr.getArray());
        return new WordBase(
                word(r),
                optional(r.getString("traditional")),
                r.getString("meaning_en"),
                r.getString("notes"),
                pos);
    }

    public Optional<WordDetail> detail(UUID wordId, UUID release) {
        support.requireScope(release);
        String scope = release == null ? "" : " AND p.release_id=?";
        Object[] args = release == null ? new Object[] {wordId} : new Object[] {wordId, release};
        var selected =
                jdbc
                        .query(
                                WORDS
                                        + " WHERE p.word_id=?"
                                        + scope
                                        + " ORDER BY p.level_order,p.level_id LIMIT 1",
                                (r, i) -> base(r),
                                args)
                        .stream()
                        .findFirst();
        if (selected.isEmpty()) return Optional.empty();
        var b = selected.get();
        var w = b.word();
        int rev = w.revisionNo();
        var levels =
                jdbc.query(
                        "SELECT p.level_id,p.level_name FROM visible_catalog_words p WHERE"
                                + " p.word_id=?"
                                + scope
                                + " ORDER BY p.level_order,p.level_id",
                        (r, i) -> new LevelRef(id(r, "level_id"), r.getString("level_name")),
                        args);
        var topics =
                jdbc.query(
                        """
SELECT DISTINCT t.id,t.name FROM visible_catalog_words p
JOIN release_word_topics m ON m.release_id=p.release_id AND m.word_id=p.word_id
JOIN visible_catalog_topics t ON t.id=m.topic_id AND t.release_id=p.release_id WHERE p.word_id=?
"""
                                + scope
                                + " ORDER BY t.name,t.id",
                        (r, i) -> new TopicRef(id(r, "id"), r.getString("name")),
                        args);
        var examples =
                jdbc.query(
                        "SELECT * FROM word_revision_examples WHERE word_id=? AND revision_no=?"
                                + " ORDER BY position",
                        (r, i) ->
                                new Example(
                                        r.getInt("position"),
                                        r.getString("hanzi"),
                                        r.getString("pinyin"),
                                        r.getString("meaning_vi"),
                                        r.getString("meaning_en")),
                        wordId,
                        rev);
        var links =
                jdbc.query(
                        """
SELECT l.position,l.character_id,l.character_revision_no,c.hanzi,l.reading,
    coalesce((SELECT e->>'meaningVi' FROM jsonb_array_elements(c.readings) e WHERE e->>'pinyin'=l.reading LIMIT 1),c.meaning_vi) AS meaning_vi
FROM word_character_links l JOIN visible_catalog_characters c ON c.release_id=? AND c.character_id=l.character_id
    AND c.revision_no=l.character_revision_no
WHERE l.word_id=? AND l.revision_no=? ORDER BY l.position
""",
                        (r, i) ->
                                new WordCharacterLink(
                                        r.getInt("position"),
                                        id(r, "character_id"),
                                        r.getInt("character_revision_no"),
                                        r.getString("hanzi"),
                                        r.getString("reading"),
                                        r.getString("meaning_vi")),
                        w.releaseId(),
                        wordId,
                        rev);
        var media = support.media(w.releaseId(), "WORD", wordId, rev);
        return Optional.of(
                new WordDetail(
                        wordId,
                        w.hanzi(),
                        w.pinyin(),
                        w.meaningVi(),
                        b.meaningEn(),
                        levels,
                        topics,
                        w.releaseId(),
                        w.releaseVersion(),
                        rev,
                        b.traditional(),
                        b.notes(),
                        b.pos(),
                        examples,
                        links,
                        media.stream().filter(m -> m.format().equals("MP3")).toList(),
                        media.stream().filter(m -> !m.format().equals("MP3")).toList()));
    }
}
