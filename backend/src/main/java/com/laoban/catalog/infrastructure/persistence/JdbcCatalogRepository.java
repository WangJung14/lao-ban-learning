package com.laoban.catalog.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.application.port.out.CatalogRepository;
import com.laoban.catalog.application.port.out.DictionaryRepository;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.domain.DictionaryRanking;
import com.laoban.release.domain.ReleaseCommands.PublicRelease;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation.Counts;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.*;
import java.util.*;

@Repository
public class JdbcCatalogRepository implements CatalogRepository, DictionaryRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Autowired
    public JdbcCatalogRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public JdbcCatalogRepository(JdbcTemplate jdbc) {
        this(jdbc, new ObjectMapper());
    }

    private static UUID id(ResultSet r, String col) throws SQLException {
        return r.getObject(col, UUID.class);
    }

    private static String optional(String value) {
        return value == null || value.isEmpty() ? null : value;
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

    private void requireScope(UUID release) {
        if (release != null
                && !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "SELECT EXISTS(SELECT 1 FROM visible_catalog_levels WHERE"
                                        + " release_id=?)",
                                Boolean.class,
                                release)))
            throw new ReleaseException(
                    ReleaseException.Kind.NOT_FOUND, "Published release not found");
    }

    private record Filter(String sql, List<Object> args) {}

    private Filter filter(CatalogSearch query, boolean character) {
        StringBuilder sql = new StringBuilder(" WHERE true");
        List<Object> args = new ArrayList<>();
        if (query.releaseId() != null) {
            sql.append(" AND p.release_id=?");
            args.add(query.releaseId());
        }
        if (query.levelId() != null) {
            sql.append(" AND p.level_id=?");
            args.add(query.levelId());
        }
        if (query.topicId() != null) {
            sql.append(" ");
            sql.append(
                    character
                            ? """
AND EXISTS(SELECT 1 FROM release_word_topics m JOIN release_words w
    ON w.release_id=m.release_id AND w.word_id=m.word_id
    JOIN word_character_links l ON l.word_id=w.word_id AND l.revision_no=w.revision_no
    WHERE m.release_id=p.release_id AND m.topic_id=? AND l.character_id=p.character_id
    AND l.character_revision_no=p.revision_no)
"""
                            : " AND EXISTS(SELECT 1 FROM release_word_topics m WHERE"
                                    + " m.release_id=p.release_id AND m.word_id=p.word_id AND"
                                    + " m.topic_id=?)");
            args.add(query.topicId());
        }
        return new Filter(sql.toString(), args);
    }

    private static final String WORDS =
            """
            SELECT p.*,v.version AS release_version,w.traditional,w.notes,w.part_of_speech
            FROM visible_catalog_words p JOIN visible_catalog_levels v ON v.release_id=p.release_id
            JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
            """;

    private static Word word(ResultSet r) throws SQLException {
        return new Word(
                id(r, "word_id"),
                r.getString("hanzi"),
                r.getString("pinyin"),
                r.getString("meaning_vi"),
                id(r, "level_id"),
                r.getString("level_name"),
                id(r, "release_id"),
                r.getString("release_version"),
                r.getInt("revision_no"));
    }

    private List<Reading> readings(String raw) {
        try {
            return json.readValue(raw, new TypeReference<List<Reading>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid stored readings", e);
        }
    }

    private CharacterSummary character(ResultSet r) throws SQLException {
        return new CharacterSummary(
                id(r, "character_id"),
                id(r, "release_id"),
                r.getString("release_version"),
                r.getInt("revision_no"),
                id(r, "level_id"),
                r.getString("hanzi"),
                optional(r.getString("traditional")),
                readings(r.getString("readings")),
                r.getString("meaning_vi"),
                r.getObject("stroke_count", Integer.class),
                r.getString("radical"));
    }

    private record Hit(SearchItem item, Word word, CharacterSummary character) {}

    private record RankedPage(List<Hit> items, long total) {}

    // Contains candidates are selected by an extension-free GIN n-gram index and
    // rechecked with literal strpos. Score, dedup and pagination stay in PostgreSQL.
    private static final String RANKED_KEYS =
            """
WITH needles(channel,needle,exact_score,prefix_score,contains_score,label,simplified) AS (
    VALUES ('HANZI_SIMPLIFIED',?::text,1000,800,600,'HANZI',true),
           ('HANZI_TRADITIONAL',?::text,1000,800,600,'HANZI',false),
           ('PINYIN_PLAIN',?::text,900,700,550,'PINYIN_PLAIN',false),
           ('PINYIN_TONE',?::text,950,750,0,'PINYIN_TONE',false),
           ('VI',?::text,850,650,500,'VI',false)
), matched AS (
    SELECT k.release_id,k.entity_type,k.entity_id,k.revision_no,n.simplified,
        CASE WHEN k.key_value=n.needle THEN n.exact_score
             WHEN starts_with(k.key_value,n.needle) THEN n.prefix_score
             ELSE n.contains_score END AS score,
        CASE WHEN k.key_value=n.needle THEN n.label || '_EXACT'
             WHEN starts_with(k.key_value,n.needle) THEN n.label || '_PREFIX'
             WHEN n.label='PINYIN_PLAIN' THEN 'PINYIN_CONTAINS'
             ELSE n.label || '_CONTAINS' END AS match_type
    FROM needles n JOIN dictionary_search_keys k ON k.channel=n.channel
    JOIN visible_catalog_levels v ON v.release_id=k.release_id
    JOIN dictionary_search_projections projection ON projection.release_id=k.release_id
        AND projection.normalizer_version=k.normalizer_version
    WHERE n.needle<>'' AND k.normalizer_version=2
        AND k.grams @> dictionary_search_grams(n.needle)
        AND strpos(k.key_value,n.needle)>0
        AND (n.contains_score>0 OR starts_with(k.key_value,n.needle))
""";

    private static final String RANKED_WORDS =
            """
SELECT m.*,p.level_id,p.level_order FROM matched m
JOIN visible_catalog_words p ON p.release_id=m.release_id AND p.word_id=m.entity_id
    AND p.revision_no=m.revision_no AND m.entity_type='WORD'
""";

    private static final String RANKED_CHARACTERS =
            """
SELECT m.*,p.level_id,p.level_order FROM matched m
JOIN visible_catalog_characters p ON p.release_id=m.release_id AND p.character_id=m.entity_id
    AND p.revision_no=m.revision_no AND m.entity_type='CHARACTER'
""";

    private static final String RANKED_PAGE =
            """
), best AS (
    SELECT DISTINCT ON (entity_type,entity_id) *
    FROM eligible
    ORDER BY entity_type,entity_id,score DESC,simplified DESC,level_order,level_id,release_id
), chosen AS (
    SELECT * FROM best
    ORDER BY score DESC,simplified DESC,entity_type DESC,level_order,level_id,entity_id
    LIMIT ? OFFSET ?
), totals AS (
    SELECT count(*) AS total FROM best
), page_data AS (
    SELECT c.*,p.hanzi,p.pinyin,p.meaning_vi,p.level_name,v.version AS release_version,
        w.traditional,NULL::jsonb AS readings,NULL::integer AS stroke_count,NULL::varchar AS radical
    FROM chosen c JOIN visible_catalog_words p
        ON c.entity_type='WORD' AND p.release_id=c.release_id AND p.word_id=c.entity_id AND p.revision_no=c.revision_no
    JOIN visible_catalog_levels v ON v.release_id=p.release_id
    JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
    UNION ALL
    SELECT c.*,p.hanzi,NULL::text,p.meaning_vi,NULL::text,p.release_version,p.traditional,
        p.readings,p.stroke_count,p.radical
    FROM chosen c JOIN visible_catalog_characters p
        ON c.entity_type='CHARACTER' AND p.release_id=c.release_id AND p.character_id=c.entity_id AND p.revision_no=c.revision_no
)
SELECT totals.total,d.*,d.entity_id AS word_id,d.entity_id AS character_id
FROM totals LEFT JOIN page_data d ON true
ORDER BY d.score DESC,d.simplified DESC,d.entity_type DESC,d.level_order,d.level_id,d.entity_id
""";

    private void requireSearchProjection(CatalogSearch q) {
        List<Object> args = new ArrayList<>();
        String scope = "";
        if (q.releaseId() != null) {
            scope += " AND v.release_id=?";
            args.add(q.releaseId());
        }
        if (q.levelId() != null) {
            scope += " AND v.level_id=?";
            args.add(q.levelId());
        }
        boolean missing =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
SELECT EXISTS(SELECT 1 FROM visible_catalog_levels v
LEFT JOIN catalog_release_seals s ON s.release_id=v.release_id
LEFT JOIN dictionary_search_projections p ON p.release_id=v.release_id AND p.normalizer_version=2
WHERE (p.release_id IS NULL OR p.content_digest IS DISTINCT FROM s.content_digest
    OR (s.release_id IS NOT NULL AND (p.word_count<>s.word_count OR p.character_count<>s.character_count))
    OR (s.release_id IS NULL AND (p.word_count<>(SELECT count(*) FROM release_words w WHERE w.release_id=v.release_id)
        OR EXISTS(SELECT 1 FROM release_words w WHERE w.release_id=v.release_id AND NOT EXISTS(
            SELECT 1 FROM dictionary_search_keys k WHERE k.release_id=w.release_id
                AND k.normalizer_version=2 AND k.entity_type='WORD' AND k.channel='HANZI_SIMPLIFIED'
                AND k.entity_id=w.word_id AND k.revision_no=w.revision_no)))))
"""
                                        + scope
                                        + ")",
                                Boolean.class,
                                args.toArray()));
        if (missing) {
            throw new ReleaseException(
                    ReleaseException.Kind.UNAVAILABLE, "Dictionary search projection unavailable");
        }
    }

    private RankedPage ranked(CatalogSearch q, String type) {
        requireScope(q.releaseId());
        requireSearchProjection(q);
        var keys = DictionaryRanking.prepare(q.keyword()).keys();
        List<Object> args = new ArrayList<>();
        args.add(keys.hanzi());
        args.add(keys.hanzi());
        args.add(keys.plainPinyin());
        args.add(keys.tonePinyin());
        args.add(keys.vietnamese());
        StringBuilder matchedScope = new StringBuilder();
        if (q.releaseId() != null) {
            matchedScope.append(" AND k.release_id=?");
            args.add(q.releaseId());
        }
        if (q.levelId() != null) {
            matchedScope.append(" AND v.level_id=?");
            args.add(q.levelId());
        }
        if (!type.equals("ALL")) {
            matchedScope.append(" AND k.entity_type=?");
            args.add(type);
        }
        List<String> branches = new ArrayList<>();
        if (!type.equals("CHARACTER")) {
            var filter = filter(q, false);
            branches.add(RANKED_WORDS + filter.sql());
            args.addAll(filter.args());
        }
        if (!type.equals("WORD")) {
            var filter = filter(q, true);
            branches.add(RANKED_CHARACTERS + filter.sql());
            args.addAll(filter.args());
        }
        args.add(q.size());
        args.add((long) q.page() * q.size());
        String sql =
                RANKED_KEYS
                        + matchedScope
                        + "), eligible AS ("
                        + String.join(" UNION ALL ", branches)
                        + RANKED_PAGE;
        return Objects.requireNonNull(
                jdbc.query(
                        sql,
                        result -> {
                            List<Hit> items = new ArrayList<>();
                            long total = 0;
                            while (result.next()) {
                                total = result.getLong("total");
                                if (result.getString("entity_type") != null) {
                                    items.add(rankedHit(result));
                                }
                            }
                            return new RankedPage(items, total);
                        },
                        args.toArray()));
    }

    private Hit rankedHit(ResultSet row) throws SQLException {
        String type = row.getString("entity_type");
        String match = row.getString("match_type");
        if (type.equals("WORD")) {
            Word w = word(row);
            return new Hit(
                    new SearchItem(
                            type,
                            w.id(),
                            w.releaseId(),
                            w.releaseVersion(),
                            w.revisionNo(),
                            w.levelId(),
                            w.hanzi(),
                            optional(row.getString("traditional")),
                            List.of(w.pinyin()),
                            w.meaningVi(),
                            match),
                    w,
                    null);
        }
        CharacterSummary c = character(row);
        return new Hit(
                new SearchItem(
                        type,
                        c.id(),
                        c.releaseId(),
                        c.releaseVersion(),
                        c.revisionNo(),
                        c.levelId(),
                        c.hanzi(),
                        c.traditional(),
                        c.readings().stream().map(Reading::pinyin).toList(),
                        c.meaningVi(),
                        match),
                null,
                c);
    }

    public Page words(CatalogSearch q) {
        if (q.keyword().isBlank()) {
            requireScope(q.releaseId());
            var f = filter(q, false);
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
        var rows = ranked(q, "WORD");
        return new Page(
                rows.items().stream().map(Hit::word).toList(),
                q.page(),
                q.size(),
                rows.total(),
                (rows.total() + q.size() - 1L) / q.size());
    }

    public ResultPage<SearchItem> search(CatalogSearch q, String type) {
        var rows = ranked(q, type);
        return ResultPage.of(
                rows.items().stream().map(Hit::item).toList(), q.page(), q.size(), rows.total());
    }

    public ResultPage<CharacterSummary> characters(CatalogSearch q) {
        if (q.keyword().isBlank()) {
            requireScope(q.releaseId());
            var f = filter(q, true);
            String from = " FROM visible_catalog_characters p" + f.sql();
            long total =
                    Objects.requireNonNull(
                            jdbc.queryForObject(
                                    "SELECT count(DISTINCT p.character_id)" + from,
                                    Long.class,
                                    f.args().toArray()));
            var rows =
                    jdbc.query(
                            "SELECT DISTINCT ON (p.character_id) p.*"
                                    + from
                                    + " ORDER BY p.character_id,p.level_order,p.level_id LIMIT ?"
                                    + " OFFSET ?",
                            (r, i) -> character(r),
                            append(
                                    new ArrayList<>(f.args()),
                                    q.size(),
                                    (long) q.page() * q.size()));
            return ResultPage.of(rows, q.page(), q.size(), total);
        }
        var rows = ranked(q, "CHARACTER");
        return ResultPage.of(
                rows.items().stream().map(Hit::character).toList(),
                q.page(),
                q.size(),
                rows.total());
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
        requireScope(release);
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
        var media = media(w.releaseId(), "WORD", wordId, rev);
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

    private List<MediaDescriptor> media(UUID release, String type, UUID entity, int rev) {
        return jdbc.query(
                """
                SELECT m.*,a.source_type,o.format,o.sha256,o.size_bytes FROM visible_catalog_media m
                JOIN media_assets a ON a.id=m.asset_id JOIN media_objects o ON o.id=a.object_id
                WHERE m.release_id=? AND m.entity_type=? AND m.entity_id=? AND m.revision_no=?
                ORDER BY m.media_type,m.is_default DESC,m.position,m.reading,m.asset_id
                """,
                (r, i) ->
                        new MediaDescriptor(
                                id(r, "asset_id"),
                                r.getString("format"),
                                r.getString("sha256"),
                                r.getLong("size_bytes"),
                                r.getString("source_type"),
                                "/api/v1/media/" + id(r, "asset_id") + "/content",
                                r.getString("reading"),
                                r.getString("locale"),
                                r.getBoolean("is_default"),
                                r.getObject("position", Integer.class),
                                r.getString("alt_text"),
                                r.getString("stroke_version")),
                release,
                type,
                entity,
                rev);
    }

    private record CharacterBase(CharacterSummary character, String notes) {}

    private Optional<CharacterBase> characterBase(UUID characterId, UUID release) {
        requireScope(release);
        String scope = release == null ? "" : " AND p.release_id=?";
        Object[] args =
                release == null ? new Object[] {characterId} : new Object[] {characterId, release};
        return jdbc
                .query(
                        "SELECT p.* FROM visible_catalog_characters p WHERE p.character_id=?"
                                + scope
                                + " ORDER BY p.level_order,p.level_id LIMIT 1",
                        (r, i) -> new CharacterBase(character(r), r.getString("notes")),
                        args)
                .stream()
                .findFirst();
    }

    public Optional<CharacterDetail> character(UUID id, UUID release) {
        return characterBase(id, release)
                .map(
                        b -> {
                            var c = b.character();
                            var media = media(c.releaseId(), "CHARACTER", id, c.revisionNo());
                            return new CharacterDetail(
                                    id,
                                    c.releaseId(),
                                    c.releaseVersion(),
                                    c.revisionNo(),
                                    c.levelId(),
                                    c.hanzi(),
                                    c.traditional(),
                                    c.readings(),
                                    c.meaningVi(),
                                    c.strokeCount(),
                                    c.radical(),
                                    b.notes(),
                                    media.stream().filter(m -> m.format().equals("MP3")).toList(),
                                    media.stream()
                                            .filter(m -> m.format().equals("HANZI_WRITER_JSON"))
                                            .toList());
                        });
    }

    public ResultPage<RelatedWord> related(UUID id, CatalogSearch q) {
        var chosen =
                characterBase(id, q.releaseId())
                        .orElseThrow(
                                () ->
                                        new ReleaseException(
                                                ReleaseException.Kind.NOT_FOUND,
                                                "Published character not found"))
                        .character();
        var f = filter(q, false);
        var args = new ArrayList<>(f.args());
        args.add(id);
        args.add(chosen.revisionNo());
        // Count and paginate in PostgreSQL; only fetch occurrences for the selected page.
        String condition =
                f.sql()
                        + " "
                        + """
AND EXISTS(SELECT 1 FROM word_character_links l WHERE l.word_id=p.word_id AND l.revision_no=p.revision_no
    AND l.character_id=? AND l.character_revision_no=?)
AND EXISTS(SELECT 1 FROM visible_catalog_characters c WHERE c.release_id=p.release_id AND c.character_id=?
    AND c.revision_no=?)
""";
        Object[] filtered = append(args, id, chosen.revisionNo());
        long total =
                Objects.requireNonNull(
                        jdbc.queryForObject(
                                "SELECT count(DISTINCT p.word_id) FROM visible_catalog_words p"
                                        + condition,
                                Long.class,
                                filtered));
        List<Word> page =
                jdbc.query(
                        "SELECT DISTINCT ON (p.word_id) p.*,v.version AS release_version FROM"
                                + " visible_catalog_words p JOIN visible_catalog_levels v ON"
                                + " v.release_id=p.release_id"
                                + condition
                                + " ORDER BY p.word_id,p.level_order,p.level_id LIMIT ? OFFSET ?",
                        (r, i) -> word(r),
                        append(
                                new ArrayList<>(Arrays.asList(filtered)),
                                q.size(),
                                (long) q.page() * q.size()));
        if (page.isEmpty()) return ResultPage.of(List.of(), q.page(), q.size(), total);
        var ids = page.stream().map(Word::id).toList();
        List<Object> params = new ArrayList<>(ids);
        params.add(id);
        params.add(chosen.revisionNo());
        record Key(UUID word, int rev) {}
        record Positioned(Key key, Occurrence occurrence) {}
        var positions =
                jdbc.query(
                        "SELECT word_id,revision_no,position,reading,character_revision_no FROM"
                                + " word_character_links WHERE word_id IN ("
                                + String.join(",", Collections.nCopies(ids.size(), "?"))
                                + ") AND character_id=? AND character_revision_no=? ORDER BY"
                                + " word_id,revision_no,position",
                        (r, i) ->
                                new Positioned(
                                        new Key(id(r, "word_id"), r.getInt("revision_no")),
                                        new Occurrence(
                                                r.getInt("position"),
                                                r.getString("reading"),
                                                r.getInt("character_revision_no"))),
                        params.toArray());
        Map<Key, List<Occurrence>> occurrences = new HashMap<>();
        positions.forEach(
                p ->
                        occurrences
                                .computeIfAbsent(p.key(), k -> new ArrayList<>())
                                .add(p.occurrence()));
        return ResultPage.of(
                page.stream()
                        .map(
                                w ->
                                        new RelatedWord(
                                                w.id(),
                                                w.hanzi(),
                                                w.pinyin(),
                                                w.meaningVi(),
                                                w.levelId(),
                                                w.levelName(),
                                                w.releaseId(),
                                                w.releaseVersion(),
                                                w.revisionNo(),
                                                occurrences.getOrDefault(
                                                        new Key(w.id(), w.revisionNo()),
                                                        List.of())))
                        .toList(),
                q.page(),
                q.size(),
                total);
    }

    private static Object[] append(List<Object> args, Object... more) {
        args.addAll(Arrays.asList(more));
        return args.toArray();
    }

    public Optional<PublicRelease> release(UUID level) {
        return jdbc
                .query(
                        """
SELECT v.release_id,v.level_id,v.version,s.content_digest,s.schema_version,s.word_count,s.character_count,s.link_count,
    (SELECT count(DISTINCT entity_id) FROM visible_catalog_media m WHERE m.release_id=v.release_id
        AND m.entity_type='WORD' AND m.media_type='AUDIO' AND m.is_default) AS audio,
    (SELECT count(DISTINCT entity_id) FROM visible_catalog_media m WHERE m.release_id=v.release_id
        AND m.entity_type='CHARACTER' AND m.media_type='STROKE_DATA') AS strokes
FROM visible_catalog_levels v JOIN catalog_release_seals s ON s.release_id=v.release_id WHERE v.level_id=?
""",
                        (r, i) ->
                                new PublicRelease(
                                        id(r, "release_id"),
                                        id(r, "level_id"),
                                        r.getString("version"),
                                        r.getString("content_digest"),
                                        r.getInt("schema_version"),
                                        new Counts(
                                                r.getLong("word_count"),
                                                r.getLong("character_count"),
                                                r.getLong("link_count"),
                                                r.getLong("audio"),
                                                r.getLong("strokes"))),
                        level)
                .stream()
                .findFirst();
    }
}
