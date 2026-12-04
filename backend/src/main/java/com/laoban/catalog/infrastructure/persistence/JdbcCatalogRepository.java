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

    private static final int MAX_CANDIDATES = 100000;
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

    private record WordRow(Word word, String traditional, int order) {}

    private record CharacterRow(CharacterSummary character, int order) {}

    private record Hit(
            SearchItem item,
            DictionaryRanking.Match match,
            int order,
            Word word,
            CharacterSummary character) {}

    private static final Comparator<Hit> RANK =
            Comparator.<Hit>comparingInt(h -> h.match().score())
                    .reversed()
                    .thenComparing(h -> !h.match().simplified())
                    .thenComparingInt(h -> h.item().type().equals("WORD") ? 0 : 1)
                    .thenComparingInt(Hit::order)
                    .thenComparing(h -> h.item().levelId())
                    .thenComparing(h -> h.item().id());
    private static final Comparator<Hit> BROWSE =
            Comparator.<Hit, UUID>comparing(h -> h.item().id())
                    .thenComparingInt(Hit::order)
                    .thenComparing(h -> h.item().levelId());

    private List<WordRow> wordRows(CatalogSearch q) {
        var f = filter(q, false);
        var rows =
                jdbc.query(
                        """
SELECT p.*,v.version AS release_version,w.traditional
FROM visible_catalog_words p JOIN visible_catalog_levels v ON v.release_id=p.release_id
JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
"""
                                + f.sql()
                                + " LIMIT "
                                + (MAX_CANDIDATES + 1),
                        (r, i) ->
                                new WordRow(
                                        word(r),
                                        optional(r.getString("traditional")),
                                        r.getInt("level_order")),
                        f.args().toArray());
        bound(rows.size());
        return rows;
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

    private List<CharacterRow> characterRows(CatalogSearch q) {
        var f = filter(q, true);
        var rows =
                jdbc.query(
                        "SELECT p.* FROM visible_catalog_characters p"
                                + f.sql()
                                + " LIMIT "
                                + (MAX_CANDIDATES + 1),
                        (r, i) -> new CharacterRow(character(r), r.getInt("level_order")),
                        f.args().toArray());
        bound(rows.size());
        return rows;
    }

    private static void bound(int count) {
        if (count > MAX_CANDIDATES)
            throw new ReleaseException(
                    ReleaseException.Kind.UNAVAILABLE,
                    "Search scope exceeds current capacity; filter by level");
    }

    private static Hit hit(WordRow row, DictionaryRanking.Query query) {
        var w = row.word();
        var match =
                query.match(
                        w.hanzi(), row.traditional(), List.of(w.pinyin()), List.of(w.meaningVi()));
        return new Hit(
                new SearchItem(
                        "WORD",
                        w.id(),
                        w.releaseId(),
                        w.releaseVersion(),
                        w.revisionNo(),
                        w.levelId(),
                        w.hanzi(),
                        row.traditional(),
                        List.of(w.pinyin()),
                        w.meaningVi(),
                        match.type()),
                match,
                row.order(),
                w,
                null);
    }

    private static Hit hit(CharacterRow row, DictionaryRanking.Query query) {
        var c = row.character();
        var p = c.readings().stream().map(Reading::pinyin).toList();
        List<String> meanings = new ArrayList<>();
        meanings.add(c.meaningVi());
        c.readings().forEach(r -> meanings.add(r.meaningVi()));
        var match = query.match(c.hanzi(), c.traditional(), p, meanings);
        return new Hit(
                new SearchItem(
                        "CHARACTER",
                        c.id(),
                        c.releaseId(),
                        c.releaseVersion(),
                        c.revisionNo(),
                        c.levelId(),
                        c.hanzi(),
                        c.traditional(),
                        p,
                        c.meaningVi(),
                        match.type()),
                match,
                row.order(),
                null,
                c);
    }

    private List<Hit> hits(CatalogSearch q, String type) {
        requireScope(q.releaseId());
        List<Hit> all = new ArrayList<>();
        var query = DictionaryRanking.prepare(q.keyword());
        if (!type.equals("CHARACTER"))
            wordRows(q)
                    .forEach(
                            row -> {
                                var h = hit(row, query);
                                if (h.match().score() > 0) all.add(h);
                            });
        if (!type.equals("WORD"))
            characterRows(q)
                    .forEach(
                            row -> {
                                var h = hit(row, query);
                                if (h.match().score() > 0) all.add(h);
                            });
        Set<String> seen = new HashSet<>();
        return all.stream()
                .filter(h -> h.match().score() > 0)
                .sorted(q.keyword().isBlank() ? BROWSE : RANK)
                .filter(h -> seen.add(h.item().type() + ":" + h.item().id()))
                .toList();
    }

    private static <T> List<T> slice(List<T> rows, CatalogSearch q) {
        int start = (int) Math.min((long) q.page() * q.size(), rows.size());
        return rows.subList(start, Math.min(start + q.size(), rows.size()));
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
        var rows = hits(q, "WORD");
        return new Page(
                slice(rows, q).stream().map(Hit::word).toList(),
                q.page(),
                q.size(),
                rows.size(),
                (rows.size() + q.size() - 1L) / q.size());
    }

    public ResultPage<SearchItem> search(CatalogSearch q, String type) {
        var rows = hits(q, type);
        return ResultPage.of(
                slice(rows, q).stream().map(Hit::item).toList(), q.page(), q.size(), rows.size());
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
        var rows = hits(q, "CHARACTER");
        return ResultPage.of(
                slice(rows, q).stream().map(Hit::character).toList(),
                q.page(),
                q.size(),
                rows.size());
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
