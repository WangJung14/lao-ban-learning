package com.laoban.catalog.infrastructure.persistence;

import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.append;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.id;
import static com.laoban.catalog.infrastructure.persistence.CatalogReadSupport.word;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.application.model.CatalogDtos.CharacterDetail;
import com.laoban.catalog.application.model.CatalogDtos.CharacterSummary;
import com.laoban.catalog.application.model.CatalogDtos.Occurrence;
import com.laoban.catalog.application.model.CatalogDtos.PublicRelease;
import com.laoban.catalog.application.model.CatalogDtos.RelatedWord;
import com.laoban.catalog.application.model.CatalogDtos.ReleaseCounts;
import com.laoban.catalog.application.model.CatalogDtos.ResultPage;
import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.application.model.CatalogDtos.Word;
import com.laoban.catalog.application.port.out.DictionaryRepository;
import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.infrastructure.persistence.JdbcRankedSearch.Hit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcDictionaryRepository implements DictionaryRepository {
    private final JdbcTemplate jdbc;
    private final CatalogReadSupport support;
    private final JdbcRankedSearch search;
    private final ElasticsearchRankedSearch elasticsearch;
    private final org.springframework.transaction.support.TransactionTemplate sqlTransaction;
    private boolean singleFlightEnabled;

    @Autowired
    public JdbcDictionaryRepository(
            JdbcTemplate jdbc,
            ObjectMapper json,
            org.springframework.beans.factory.ObjectProvider<ElasticsearchRankedSearch>
                    elasticsearch,
            org.springframework.transaction.PlatformTransactionManager manager,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.max-cold-in-flight:0}")
                    int maxColdInFlight,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.early-admission:false}")
                    boolean earlyAdmission,
            @org.springframework.beans.factory.annotation.Value("${search.sql.cold-wait-ms:0}")
                    int waitMillis,
            @org.springframework.beans.factory.annotation.Value("${search.sql.cold-max-waiters:0}")
                    int maxWaiters,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.scoped-work-mem-mib:0}")
                    int scopedWorkMemMiB,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.scoped-exists-guard:false}")
                    boolean scopedExistsGuard,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.page-window-enabled:false}")
                    boolean pageWindowEnabled,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.single-flight-enabled:false}")
                    boolean singleFlightEnabled,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.adaptive-cache:false}")
                    boolean adaptiveCache,
            @org.springframework.beans.factory.annotation.Value(
                            "${search.sql.fair-admission:false}")
                    boolean fairAdmission) {
        this(
                jdbc,
                json,
                elasticsearch.getIfAvailable(),
                manager,
                maxColdInFlight,
                earlyAdmission,
                waitMillis,
                maxWaiters,
                scopedWorkMemMiB,
                scopedExistsGuard,
                pageWindowEnabled,
                adaptiveCache,
                fairAdmission);
        if (singleFlightEnabled && (!pageWindowEnabled || !earlyAdmission || maxColdInFlight < 1)) {
            throw new IllegalArgumentException("Single-flight requires bounded early page windows");
        }
        this.singleFlightEnabled = singleFlightEnabled;
    }

    public JdbcDictionaryRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this(jdbc, json, (ElasticsearchRankedSearch) null);
    }

    public JdbcDictionaryRepository(
            JdbcTemplate jdbc, ObjectMapper json, ElasticsearchRankedSearch elasticsearch) {
        this(jdbc, json, elasticsearch, null, 0, false, 0, 0, 0, false, false, false, false);
    }

    public JdbcDictionaryRepository(
            JdbcTemplate jdbc, ObjectMapper json, boolean scopedExistsGuard) {
        this(
                jdbc,
                json,
                (ElasticsearchRankedSearch) null,
                null,
                0,
                false,
                0,
                0,
                0,
                scopedExistsGuard,
                false,
                false,
                false);
    }

    private JdbcDictionaryRepository(
            JdbcTemplate jdbc,
            ObjectMapper json,
            ElasticsearchRankedSearch elasticsearch,
            org.springframework.transaction.PlatformTransactionManager manager,
            int maxColdInFlight,
            boolean earlyAdmission,
            int waitMillis,
            int maxWaiters,
            int scopedWorkMemMiB,
            boolean scopedExistsGuard,
            boolean pageWindowEnabled,
            boolean adaptiveCache,
            boolean fairAdmission) {
        this.jdbc = jdbc;
        this.support = new CatalogReadSupport(jdbc, json);
        this.search =
                new JdbcRankedSearch(
                        jdbc,
                        support,
                        maxColdInFlight,
                        earlyAdmission,
                        waitMillis,
                        maxWaiters,
                        scopedWorkMemMiB,
                        scopedExistsGuard,
                        pageWindowEnabled,
                        adaptiveCache,
                        fairAdmission);
        this.elasticsearch = elasticsearch;
        this.sqlTransaction =
                manager == null
                        ? null
                        : new org.springframework.transaction.support.TransactionTemplate(manager);
        if (sqlTransaction != null) {
            sqlTransaction.setReadOnly(true);
            sqlTransaction.setIsolationLevel(
                    org.springframework.transaction.TransactionDefinition
                            .ISOLATION_REPEATABLE_READ);
            sqlTransaction.setPropagationBehavior(
                    org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }
    }

    public JdbcDictionaryRepository(JdbcTemplate jdbc) {
        this(jdbc, new ObjectMapper());
    }

    <T> T sql(java.util.function.Supplier<T> work) {
        return sqlTransaction == null
                ? work.get()
                : Objects.requireNonNull(sqlTransaction.execute(status -> work.get()));
    }

    private JdbcRankedSearch.RankedPage sqlRanked(CatalogSearch q, String type) {
        java.util.function.Supplier<JdbcRankedSearch.RankedPage> work =
                () ->
                        search.withEarlyAdmission(
                                q, type, reserved -> sql(() -> search.ranked(q, type, reserved)));
        return singleFlightEnabled ? search.withWindowFlight(q, type, work) : work.get();
    }

    JdbcRankedSearch.RankedPage ranked(CatalogSearch q, String type) {
        return elasticsearch == null
                ? sqlRanked(q, type)
                : elasticsearch.trySearch(q, type).orElseGet(() -> sqlRanked(q, type));
    }

    public ResultPage<SearchItem> search(CatalogSearch q, String type) {
        var rows = ranked(q, type);
        return ResultPage.of(
                rows.items().stream().map(Hit::item).toList(), q.page(), q.size(), rows.total());
    }

    public ResultPage<CharacterSummary> characters(CatalogSearch q) {
        if (q.keyword().isBlank()) return sql(() -> browseCharacters(q));
        var rows = ranked(q, "CHARACTER");
        return ResultPage.of(
                rows.items().stream().map(Hit::character).toList(),
                q.page(),
                q.size(),
                rows.total());
    }

    private ResultPage<CharacterSummary> browseCharacters(CatalogSearch q) {
        support.requireScope(q.releaseId());
        var f = support.filter(q, true);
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
                        (r, i) -> support.character(r),
                        append(new ArrayList<>(f.args()), q.size(), (long) q.page() * q.size()));
        return ResultPage.of(rows, q.page(), q.size(), total);
    }

    private record CharacterBase(CharacterSummary character, String notes) {}

    private Optional<CharacterBase> characterBase(UUID characterId, UUID release) {
        support.requireScope(release);
        String scope = release == null ? "" : " AND p.release_id=?";
        Object[] args =
                release == null ? new Object[] {characterId} : new Object[] {characterId, release};
        return jdbc
                .query(
                        "SELECT p.* FROM visible_catalog_characters p WHERE p.character_id=?"
                                + scope
                                + " ORDER BY p.level_order,p.level_id LIMIT 1",
                        (r, i) -> new CharacterBase(support.character(r), r.getString("notes")),
                        args)
                .stream()
                .findFirst();
    }

    public Optional<CharacterDetail> character(UUID id, UUID release) {
        return characterBase(id, release)
                .map(
                        b -> {
                            var c = b.character();
                            var media =
                                    support.media(c.releaseId(), "CHARACTER", id, c.revisionNo());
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
                                        new CatalogException(
                                                CatalogException.Kind.NOT_FOUND,
                                                "Published character not found"))
                        .character();
        var f = support.filter(q, false);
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
                                        new ReleaseCounts(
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
