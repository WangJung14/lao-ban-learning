package com.laoban.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.application.model.CatalogDtos.ResultPage;
import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.domain.DictionaryRanking;
import com.laoban.catalog.infrastructure.persistence.JdbcCatalogRepository;
import com.laoban.catalog.infrastructure.persistence.JdbcDictionaryRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class DictionarySearchProjectionIntegrationTest {
    private static final String DIGEST = "a".repeat(64);
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID CURRICULUM = UUID.randomUUID();
    private static final UUID LEVEL_A = UUID.randomUUID();
    private static final UUID LEVEL_B = UUID.randomUUID();
    private static final UUID RELEASE_A = UUID.randomUUID();
    private static final UUID RELEASE_B = UUID.randomUUID();
    private static final UUID SHARED = UUID.randomUUID();
    private static final UUID STAR = UUID.randomUUID();
    private static final UUID MELON = UUID.randomUUID();
    private static final UUID NOODLES = UUID.randomUUID();
    private static final UUID CHARACTER = UUID.randomUUID();
    private static final UUID TOPIC_A = UUID.randomUUID();

    @Test
    void backfillsSealedReleasesAndRanksLiteralQueriesWithoutLosingPagesOrRights()
            throws Exception {
        try (var db = new PostgreSQLContainer<>("postgres:17-alpine")) {
            db.start();
            var source =
                    new DriverManagerDataSource(
                            db.getJdbcUrl(), db.getUsername(), db.getPassword());
            var jdbc = new JdbcTemplate(source);
            Flyway.configure()
                    .dataSource(source)
                    .locations("classpath:db/migration")
                    .target("25")
                    .load()
                    .migrate();

            // Test-only SQL fixture for the read model, not a substitute for publish API tests.
            new TransactionTemplate(new DataSourceTransactionManager(source))
                    .executeWithoutResult(status -> seedV25(jdbc));
            Flyway.configure()
                    .dataSource(source)
                    .locations("classpath:db/migration")
                    .target("26")
                    .load()
                    .migrate();
            // Prevent background cleanup on this isolated fixture so the upgrade must
            // actually drain a nonempty pending list created by the V27 backfill.
            jdbc.execute("ALTER TABLE dictionary_search_keys SET (autovacuum_enabled=false)");
            jdbc.execute("CREATE EXTENSION pgstattuple");
            Flyway.configure()
                    .dataSource(source)
                    .locations("classpath:db/migration")
                    .target("27")
                    .load()
                    .migrate();
            assertThat(pendingTuples(jdbc)).isPositive();
            String before = projectionFingerprint(jdbc);
            long pendingBefore = pendingTuples(jdbc);

            Flyway flyway =
                    Flyway.configure()
                            .dataSource(source)
                            .locations("classpath:db/migration")
                            .load();
            flyway.migrate();
            flyway.validate();
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("30");
            assertThat(projectionFingerprint(jdbc)).isEqualTo(before);
            assertThat(pendingTuples(jdbc)).isZero();
            assertThat(
                            jdbc.queryForObject(
                                    """
SELECT 'fastupdate=off'=ANY(reloptions) FROM pg_class
WHERE oid='dictionary_search_grams_idx'::regclass
""",
                                    Boolean.class))
                    .isTrue();
            System.out.println(
                    "R0703_UPGRADE pending tuples "
                            + pendingBefore
                            + " -> "
                            + pendingTuples(jdbc)
                            + "; projection fingerprint unchanged");
            assertQueryGrams(jdbc);
            verifyIndexOutbox(jdbc, source);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM dictionary_search_projections",
                                    Long.class))
                    .isEqualTo(2L);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT word_count FROM dictionary_search_projections WHERE"
                                            + " release_id=?",
                                    Long.class,
                                    RELEASE_A))
                    .isEqualTo(3L);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT character_count FROM dictionary_search_projections"
                                            + " WHERE release_id=?",
                                    Long.class,
                                    RELEASE_A))
                    .isEqualTo(1L);

            var catalog = new JdbcDictionaryRepository(jdbc);
            assertThat(catalog.search(query("na3r"), "WORD").items())
                    .singleElement()
                    .satisfies(
                            item -> {
                                assertThat(item.id()).isEqualTo(SHARED);
                                assertThat(item.releaseId()).isEqualTo(RELEASE_A);
                                assertThat(item.revisionNo()).isEqualTo(1);
                                assertThat(item.matchType()).isEqualTo("PINYIN_TONE_EXACT");
                            });
            assertThat(
                            catalog.search(
                                            new CatalogSearch("na3r", null, null, 0, 20, RELEASE_B),
                                            "WORD")
                                    .items())
                    .singleElement()
                    .satisfies(item -> assertThat(item.revisionNo()).isEqualTo(2));
            assertThat(catalog.search(query("哪兒"), "WORD").items())
                    .singleElement()
                    .satisfies(item -> assertThat(item.matchType()).isEqualTo("HANZI_EXACT"));
            assertThat(catalog.search(query("mian4tiao2r"), "WORD").items())
                    .singleElement()
                    .satisfies(item -> assertThat(item.matchType()).isEqualTo("PINYIN_TONE_EXACT"));

            var prefix = catalog.search(query("xi1"), "ALL");
            assertThat(prefix.items())
                    .extracting(SearchItem::id)
                    .containsExactly(MELON, STAR, CHARACTER);
            assertThat(prefix.items())
                    .extracting(SearchItem::matchType)
                    .containsExactly(
                            "PINYIN_TONE_PREFIX", "PINYIN_PLAIN_PREFIX", "PINYIN_PLAIN_PREFIX");
            assertThat(catalog.characters(query("synthetic reading")).items())
                    .singleElement()
                    .satisfies(item -> assertThat(item.id()).isEqualTo(CHARACTER));
            assertThat(new JdbcCatalogRepository(jdbc).words(query("na3r")).items())
                    .singleElement()
                    .satisfies(item -> assertThat(item.id()).isEqualTo(SHARED));

            // Every matched channel must agree with the pure Java ranking oracle.
            for (String keyword :
                    List.of(
                            "xi1",
                            "xing1",
                            "xìng",
                            "星",
                            "na3r",
                            "哪兒",
                            "mian4tiao2r",
                            "fixture tie",
                            "synthetic reading")) {
                var items = catalog.search(query(keyword), "ALL").items();
                for (var item : items) {
                    List<String> meanings = new ArrayList<>();
                    meanings.add(item.meaningVi());
                    if (item.type().equals("CHARACTER")) {
                        meanings.add("Synthetic reading");
                        meanings.add("Alternate reading");
                    }
                    var expected =
                            DictionaryRanking.match(
                                    keyword,
                                    item.hanzi(),
                                    item.traditional(),
                                    item.pinyin(),
                                    meanings);
                    assertThat(item.matchType())
                            .as("keyword %s, entity %s", keyword, item.id())
                            .isEqualTo(expected.type());
                }
            }

            List<UUID> pageIds = new ArrayList<>();
            for (int page = 0; page < 4; page++) {
                var result =
                        catalog.search(
                                new CatalogSearch("fixture tie", null, null, page, 1), "WORD");
                assertThat(result.totalElements()).isEqualTo(4);
                assertThat(result.totalPages()).isEqualTo(4);
                assertThat(result.items()).hasSize(1);
                pageIds.add(result.items().getFirst().id());
            }
            assertThat(pageIds).containsExactlyInAnyOrder(SHARED, STAR, MELON, NOODLES);
            assertThat(pageIds.getLast()).isEqualTo(NOODLES);
            var beyond =
                    catalog.search(new CatalogSearch("fixture tie", null, null, 10, 1), "WORD");
            assertThat(beyond.items()).isEmpty();
            assertThat(beyond.totalElements()).isEqualTo(4);
            for (String literal : List.of("%", "_", "' OR 1=1 --", "not-a-fixture")) {
                assertThat(catalog.search(query(literal), "ALL").totalElements()).isZero();
            }

            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "UPDATE dictionary_search_keys SET key_value='tampered'"
                                                    + " WHERE release_id=?",
                                            RELEASE_A))
                    .isInstanceOf(DataAccessException.class);
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "DELETE FROM dictionary_search_projections WHERE"
                                                    + " release_id=?",
                                            RELEASE_A))
                    .isInstanceOf(DataAccessException.class);
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            """
INSERT INTO dictionary_search_keys(release_id,normalizer_version,entity_type,entity_id,revision_no,key_no,channel,key_value)
VALUES (?,2,'WORD',?,1,999,'VI','tampered')
""",
                                            RELEASE_A,
                                            SHARED))
                    .isInstanceOf(DataAccessException.class);

            assertCompleteRankingOracle(catalog);
            assertEligibleScopeAndPlan(jdbc, source, catalog);
            verifyManagedPageCache(jdbc, source, catalog);
            verifySingletonGlobalCache(jdbc, source, catalog);

            // Text rights change is live authorization; immutable keys do not grant access.
            rights(jdbc, RELEASE_A, "RESTRICTED");
            assertThat(catalog.search(query("xi1"), "ALL").items()).isEmpty();
            assertThat(catalog.search(query("na3r"), "WORD").items())
                    .singleElement()
                    .satisfies(item -> assertThat(item.releaseId()).isEqualTo(RELEASE_B));
            assertThatThrownBy(
                            () ->
                                    catalog.search(
                                            new CatalogSearch("na3r", null, null, 0, 20, RELEASE_A),
                                            "WORD"))
                    .isInstanceOf(CatalogException.class);
            // Wrong-digest clearance cannot restore an otherwise restricted release.
            rights(jdbc, RELEASE_A, "CLEARED", "b".repeat(64));
            assertThat(catalog.search(query("xi1"), "ALL").items()).isEmpty();
            rights(jdbc, RELEASE_A, "CLEARED");
            assertThat(catalog.search(query("xi1"), "ALL").items()).hasSize(3);
            jdbc.update("UPDATE levels SET archived=true WHERE id=?", LEVEL_A);
            assertThat(catalog.search(query("xi1"), "ALL").items()).isEmpty();
            jdbc.update("UPDATE levels SET archived=false WHERE id=?", LEVEL_A);
            jdbc.update("UPDATE catalog_releases SET status='RETIRED' WHERE id=?", RELEASE_A);
            assertThat(catalog.search(query("xi1"), "ALL").items()).isEmpty();
            jdbc.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?", RELEASE_A);
            assertThat(catalog.search(query("xi1"), "ALL").items()).hasSize(3);
            jdbc.update("UPDATE curriculums SET archived=true WHERE id=?", CURRICULUM);
            assertThat(catalog.search(query("fixture tie"), "ALL").items()).isEmpty();
        }
    }

    private static void verifyManagedPageCache(
            JdbcTemplate jdbc, DriverManagerDataSource source, JdbcDictionaryRepository catalog) {
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.setReadOnly(true);
        tx.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var registry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        io.micrometer.core.instrument.Metrics.addRegistry(registry);
        try {
            var hit = registry.counter("laoban.dictionary.sql.page_cache", "outcome", "hit");
            var miss = registry.counter("laoban.dictionary.sql.page_cache", "outcome", "miss");
            var query = new CatalogSearch("fixture tie", null, null, 500, 20, RELEASE_A);
            var expected = catalog.search(query, "ALL");
            assertThat(expected.items()).isEmpty();
            assertThat(expected.totalElements()).isPositive();
            assertThat(cachedSearch(tx, catalog, query, "ALL")).isEqualTo(expected);
            assertThat(miss.count()).isEqualTo(1.0);
            assertThat(cachedSearch(tx, catalog, query, "ALL")).isEqualTo(expected);
            assertThat(hit.count()).isEqualTo(1.0);

            var first = new CatalogSearch("fixture tie", null, null, 0, 1, RELEASE_A);
            var firstExpected = catalog.search(first, "ALL");
            assertThat(firstExpected.items()).hasSize(1);
            assertThat(cachedSearch(tx, catalog, first, "ALL")).isEqualTo(firstExpected);
            assertThat(cachedSearch(tx, catalog, first, "ALL")).isEqualTo(firstExpected);
            assertThat(hit.count()).isEqualTo(2.0);

            // A cached result must not survive current visibility denial.
            rights(jdbc, RELEASE_A, "RESTRICTED");
            assertThatThrownBy(() -> tx.execute(s -> catalog.search(first, "ALL")))
                    .isInstanceOf(CatalogException.class);
            assertThatThrownBy(() -> tx.execute(s -> catalog.search(query, "ALL")))
                    .isInstanceOf(CatalogException.class);
            assertThat(hit.count()).isEqualTo(2.0);
            rights(jdbc, RELEASE_A, "CLEARED");
            jdbc.update("UPDATE catalog_releases SET status='RETIRED' WHERE id=?", RELEASE_A);
            assertThatThrownBy(() -> tx.execute(s -> catalog.search(first, "ALL")))
                    .isInstanceOf(CatalogException.class);
            jdbc.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?", RELEASE_A);
            assertThat(cachedSearch(tx, catalog, first, "ALL")).isEqualTo(firstExpected);
            assertThat(hit.count()).isEqualTo(3.0);

            // Different scope, type and page are independent keys. Legacy/global/topic
            // queries and non-RR reads are not eligible for reuse.
            var other = new CatalogSearch("fixture tie", null, null, 0, 1, RELEASE_B);
            assertThat(cachedSearch(tx, catalog, other, "ALL"))
                    .isEqualTo(catalog.search(other, "ALL"));
            assertThat(cachedSearch(tx, catalog, first, "WORD"))
                    .isEqualTo(catalog.search(first, "WORD"));
            assertThat(hit.count()).isEqualTo(3.0);
            var global = new CatalogSearch("fixture tie", null, null, 0, 1);
            assertThat(cachedSearch(tx, catalog, global, "ALL"))
                    .isEqualTo(catalog.search(global, "ALL"));
            assertThat(hit.count()).isEqualTo(3.0);
        } finally {
            io.micrometer.core.instrument.Metrics.removeRegistry(registry);
            registry.close();
        }
    }

    private static void verifySingletonGlobalCache(
            JdbcTemplate jdbc, DriverManagerDataSource source, JdbcDictionaryRepository catalog) {
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.setReadOnly(true);
        tx.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var registry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        io.micrometer.core.instrument.Metrics.addRegistry(registry);
        try {
            var hit = registry.counter("laoban.dictionary.sql.page_cache", "outcome", "hit");
            var global = new CatalogSearch("fixture tie", null, null, 0, 2);
            var explicit = new CatalogSearch("fixture tie", null, null, 0, 2, RELEASE_A);
            var multi = catalog.search(global, "ALL");
            rights(jdbc, RELEASE_B, "RESTRICTED");
            var expected = catalog.search(explicit, "ALL");
            assertThat(cachedSearch(tx, catalog, global, "ALL")).isEqualTo(expected);
            double firstHits = hit.count();
            assertThat(cachedSearch(tx, catalog, global, "ALL")).isEqualTo(expected);
            assertThat(hit.count()).isEqualTo(firstHits + 1);
            assertThat(cachedSearch(tx, catalog, explicit, "ALL")).isEqualTo(expected);
            assertThat(hit.count()).isEqualTo(firstHits + 2);
            rights(jdbc, RELEASE_B, "CLEARED");
            assertThat(cachedSearch(tx, catalog, global, "ALL")).isEqualTo(multi);
            assertThat(hit.count()).isEqualTo(firstHits + 2);
            rights(jdbc, RELEASE_A, "RESTRICTED");
            assertThat(cachedSearch(tx, catalog, global, "ALL"))
                    .isEqualTo(catalog.search(global, "ALL"));
            rights(jdbc, RELEASE_B, "RESTRICTED");
            assertThat(cachedSearch(tx, catalog, global, "ALL").totalElements()).isZero();
        } finally {
            rights(jdbc, RELEASE_A, "CLEARED");
            rights(jdbc, RELEASE_B, "CLEARED");
            io.micrometer.core.instrument.Metrics.removeRegistry(registry);
            registry.close();
        }
    }

    private static ResultPage<SearchItem> cachedSearch(
            TransactionTemplate tx,
            JdbcDictionaryRepository catalog,
            CatalogSearch query,
            String type) {
        return tx.execute(s -> catalog.search(query, type));
    }

    private record OracleRow(
            String type,
            UUID id,
            UUID release,
            UUID level,
            int order,
            int revision,
            String hanzi,
            String traditional,
            List<String> pinyin,
            List<String> meanings,
            boolean inTopic) {}

    private record OracleHit(OracleRow row, DictionaryRanking.Match match) {}

    private static void assertCompleteRankingOracle(JdbcDictionaryRepository catalog) {
        // Independent full fixture universe: compute winners BEFORE pagination, not just
        // match labels for SQL-returned rows. Include duplicate script and reading hits,
        // competing release scores, and topic filters that must precede global dedup.
        var rows =
                List.of(
                        new OracleRow(
                                "WORD",
                                SHARED,
                                RELEASE_A,
                                LEVEL_A,
                                1,
                                1,
                                "哪儿",
                                "哪兒",
                                List.of("nǎr"),
                                List.of("Fixture tie alpha"),
                                false),
                        new OracleRow(
                                "WORD",
                                SHARED,
                                RELEASE_B,
                                LEVEL_B,
                                2,
                                2,
                                "哪儿",
                                "哪兒",
                                List.of("nǎr"),
                                List.of("alpha Fixture tie beta"),
                                false),
                        new OracleRow(
                                "WORD",
                                STAR,
                                RELEASE_A,
                                LEVEL_A,
                                1,
                                1,
                                "星",
                                "星",
                                List.of("xīng"),
                                List.of("Fixture tie star"),
                                true),
                        new OracleRow(
                                "WORD",
                                MELON,
                                RELEASE_A,
                                LEVEL_A,
                                1,
                                1,
                                "西瓜",
                                "",
                                List.of("xī guā"),
                                List.of("Fixture tie melon"),
                                false),
                        new OracleRow(
                                "WORD",
                                NOODLES,
                                RELEASE_B,
                                LEVEL_B,
                                2,
                                1,
                                "面条儿",
                                "麵條兒",
                                List.of("miàn tiáor"),
                                List.of("Fixture tie noodles"),
                                false),
                        new OracleRow(
                                "CHARACTER",
                                CHARACTER,
                                RELEASE_A,
                                LEVEL_A,
                                1,
                                1,
                                "星",
                                "",
                                List.of("xīng", "xìng"),
                                List.of(
                                        "Fixture star character",
                                        "Synthetic reading",
                                        "Alternate reading"),
                                true));
        Comparator<OracleHit> winner =
                Comparator.comparingInt((OracleHit hit) -> hit.match().score())
                        .reversed()
                        .thenComparing(hit -> hit.match().simplified(), Comparator.reverseOrder())
                        .thenComparingInt(hit -> hit.row().order())
                        .thenComparing(hit -> hit.row().level().toString())
                        .thenComparing(hit -> hit.row().release().toString());
        Comparator<OracleHit> pageOrder =
                Comparator.comparingInt((OracleHit hit) -> hit.match().score())
                        .reversed()
                        .thenComparing(hit -> hit.match().simplified(), Comparator.reverseOrder())
                        .thenComparing(hit -> hit.row().type(), Comparator.reverseOrder())
                        .thenComparingInt(hit -> hit.row().order())
                        .thenComparing(hit -> hit.row().level().toString())
                        .thenComparing(hit -> hit.row().id().toString());
        record Scope(UUID release, UUID level, UUID topic) {}
        var scopes =
                List.of(
                        new Scope(null, null, null),
                        new Scope(RELEASE_A, null, null),
                        new Scope(RELEASE_B, null, null),
                        new Scope(null, LEVEL_A, TOPIC_A),
                        new Scope(RELEASE_A, LEVEL_B, null));
        for (String keyword :
                List.of(
                        "星",
                        "xi1",
                        "xing",
                        "xìng",
                        "na3r",
                        "哪兒",
                        "儿",
                        "mian4tiao2r",
                        "fixture tie",
                        "alpha",
                        "synthetic reading",
                        "reading",
                        "not-a-fixture",
                        "%")) {
            for (String type : List.of("ALL", "WORD", "CHARACTER")) {
                for (Scope scope : scopes) {
                    Map<String, OracleHit> unique = new LinkedHashMap<>();
                    for (OracleRow row : rows) {
                        if ((!type.equals("ALL") && !row.type().equals(type))
                                || (scope.release() != null
                                        && !scope.release().equals(row.release()))
                                || (scope.level() != null && !scope.level().equals(row.level()))
                                || (scope.topic() != null && !row.inTopic())) {
                            continue;
                        }
                        var match =
                                DictionaryRanking.match(
                                        keyword,
                                        row.hanzi(),
                                        row.traditional(),
                                        row.pinyin(),
                                        row.meanings());
                        if (match.score() > 0) {
                            var hit = new OracleHit(row, match);
                            unique.merge(
                                    row.type() + row.id(),
                                    hit,
                                    (a, b) -> winner.compare(a, b) <= 0 ? a : b);
                        }
                    }
                    var expected = unique.values().stream().sorted(pageOrder).toList();
                    for (int page = 0; page <= (expected.size() + 1) / 2; page++) {
                        var actual =
                                catalog.search(
                                        new CatalogSearch(
                                                keyword,
                                                scope.level(),
                                                scope.topic(),
                                                page,
                                                2,
                                                scope.release()),
                                        type);
                        var slice = expected.stream().skip(page * 2L).limit(2).toList();
                        assertThat(actual.totalElements())
                                .as("keyword=%s type=%s scope=%s", keyword, type, scope)
                                .isEqualTo(expected.size());
                        assertThat(actual.items()).hasSize(slice.size());
                        for (int i = 0; i < slice.size(); i++) {
                            var hit = actual.items().get(i);
                            var want = slice.get(i);
                            assertThat(hit.type()).isEqualTo(want.row().type());
                            assertThat(hit.id()).isEqualTo(want.row().id());
                            assertThat(hit.releaseId()).isEqualTo(want.row().release());
                            assertThat(hit.revisionNo()).isEqualTo(want.row().revision());
                            assertThat(hit.matchType()).isEqualTo(want.match().type());
                        }
                    }
                }
            }
        }
    }

    private static void assertEligibleScopeAndPlan(
            JdbcTemplate jdbc, DriverManagerDataSource source, JdbcDictionaryRepository catalog)
            throws Exception {
        var topicQuery = new CatalogSearch("xi1", LEVEL_A, TOPIC_A, 0, 20, RELEASE_A);
        assertThat(catalog.search(topicQuery, "ALL").items())
                .extracting(SearchItem::id)
                .containsExactly(STAR, CHARACTER);
        assertThat(catalog.search(topicQuery, "WORD").items())
                .extracting(SearchItem::id)
                .containsExactly(STAR);
        assertThat(catalog.search(topicQuery, "CHARACTER").items())
                .extracting(SearchItem::id)
                .containsExactly(CHARACTER);
        assertThat(
                        catalog.search(
                                        new CatalogSearch(
                                                "xi1", LEVEL_B, TOPIC_A, 0, 20, RELEASE_A),
                                        "ALL")
                                .items())
                .isEmpty();
        assertThat(catalog.search(new CatalogSearch("xi1", null, TOPIC_A, 0, 20), "ALL").items())
                .extracting(SearchItem::id)
                .containsExactly(STAR, CHARACTER);

        class Capture extends JdbcTemplate {
            String sql;
            Object[] bindings;

            Capture() {
                super(source);
            }

            @Override
            public <T> T query(String statement, ResultSetExtractor<T> extractor, Object... args) {
                if (statement.startsWith("WITH needles")) {
                    sql = statement;
                    bindings = args.clone();
                }
                return super.query(statement, extractor, args);
            }
        }
        var capture = new Capture();
        var result =
                new JdbcDictionaryRepository(capture)
                        .search(
                                new CatalogSearch("fixture tie", null, null, 0, 1, RELEASE_A),
                                "ALL");
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(capture.sql)
                .contains("eligible_releases AS MATERIALIZED")
                .doesNotContain("visible_catalog_words", "visible_catalog_characters");
        assertThat(capture.sql)
                .contains(
                        "max(rank_key)",
                        "GROUP BY entity_type,entity_id,revision_no",
                        "candidates AS (",
                        "scoped_projection AS MATERIALIZED",
                        "CASE WHEN (SELECT managed FROM scoped_projection)")
                .doesNotContain(
                        "GROUP BY k.release_id",
                        "DISTINCT ON (entity_type,entity_id)",
                        "JOIN release_character_revisions");
        var plan =
                new ObjectMapper()
                        .readTree(
                                jdbc.queryForObject(
                                        "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + capture.sql,
                                        String.class,
                                        capture.bindings))
                        .get(0)
                        .get("Plan");
        assertThat(membershipScanLoops(plan)).isZero();
        // Equal normalized needles share the Hanzi channels. A marked/numbered
        // Pinyin term creates distinct groups; the complete oracle compares their results.
        var shared = new JdbcDictionaryRepository(capture);
        shared.search(new CatalogSearch("fixture", null, null, 0, 2, RELEASE_A), "ALL");
        assertThat(capture.sql)
                .contains(
                        "k.channel IN"
                                + " ('HANZI_SIMPLIFIED','HANZI_TRADITIONAL','PINYIN_PLAIN','VI')");
        var all =
                shared.search(
                        new CatalogSearch("fixture tie", null, null, 0, 20, RELEASE_A), "ALL");
        var tail =
                shared.search(new CatalogSearch("fixture tie", null, null, 2, 1, RELEASE_A), "ALL");
        assertThat(tail.totalElements()).isEqualTo(all.totalElements());
        assertThat(tail.items()).containsExactly(all.items().getLast());
        assertThat(capture.sql)
                .contains("page_bounds AS MATERIALIZED", "tail_offset", "actual_size");
        assertThat(
                        shared.search(
                                        new CatalogSearch(
                                                "fixture tie", null, null, 99, 1, RELEASE_A),
                                        "ALL")
                                .items())
                .isEmpty();
        var topicPage = new JdbcDictionaryRepository(capture).search(topicQuery, "ALL");
        assertThat(topicPage.items()).extracting(SearchItem::id).containsExactly(STAR, CHARACTER);
        assertThat(capture.sql)
                .contains("GROUP BY k.release_id", "JOIN release_character_revisions")
                .doesNotContain("scoped_projection AS MATERIALIZED");
        List<JsonNode> rightsScans = new ArrayList<>();
        collectRightsScans(plan, rightsScans);
        assertThat(rightsScans).hasSize(1);
        assertThat(rightsScans.getFirst().path("Actual Loops").asLong()).isEqualTo(1);
        System.out.println(
                "R07.01 scoped rights scan loops: "
                        + rightsScans.getFirst().path("Actual Loops").asLong());
    }

    private static long membershipScanLoops(JsonNode node) {
        String relation = node.path("Relation Name").asText();
        long loops =
                List.of("release_words", "release_character_revisions").contains(relation)
                        ? node.path("Actual Loops").asLong()
                        : 0;
        for (JsonNode child : node.path("Plans")) {
            loops += membershipScanLoops(child);
        }
        return loops;
    }

    private static void collectRightsScans(JsonNode node, List<JsonNode> result) {
        if ("release_distribution_decisions".equals(node.path("Relation Name").asText())) {
            result.add(node);
        }
        for (JsonNode child : node.path("Plans")) {
            collectRightsScans(child, result);
        }
    }

    private static CatalogSearch query(String keyword) {
        return new CatalogSearch(keyword, null, null, 0, 20);
    }

    private static long pendingTuples(JdbcTemplate jdbc) {
        return jdbc.queryForObject(
                "SELECT pending_tuples FROM pgstatginindex('dictionary_search_grams_idx')",
                Long.class);
    }

    private static String projectionFingerprint(JdbcTemplate jdbc) {
        // Canonical rows include release ID, pinned revision, key value, grams and marker counts.
        return jdbc.queryForObject(
                """
SELECT md5(coalesce((SELECT string_agg(to_jsonb(k)::text, E'\\n'
    ORDER BY release_id,entity_type,entity_id,revision_no,key_no)
    FROM dictionary_search_keys k),'') || '|' ||
    coalesce((SELECT string_agg(to_jsonb(p)::text, E'\\n' ORDER BY release_id)
    FROM dictionary_search_projections p),'') || '|' ||
    coalesce((SELECT string_agg(to_jsonb(s)::text, E'\\n' ORDER BY release_id)
    FROM catalog_release_seals s),''))
""",
                String.class);
    }

    private static void assertQueryGrams(JdbcTemplate jdbc) {
        // Unicode character lengths, repeated grams, combining marks, punctuation,
        // and literal false positives which must be eliminated by strpos.
        assertThat(
                        jdbc.queryForObject(
                                """
WITH samples(value) AS (VALUES ('a'),('aa'),('aaaa'),('abcXbcd'),('abcd'),
    ('中文'),('中国中文词'),('𠀀字'),('nǐhǎo'),('lü'),('a%b_c'),('xin|'),(''))
SELECT count(*) FROM samples hay CROSS JOIN samples needle
WHERE needle.value<>'' AND strpos(hay.value,needle.value)>0
    AND NOT (dictionary_search_grams(hay.value) @> dictionary_search_query_grams(needle.value))
""",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                """
SELECT dictionary_search_grams('abcXbcd') @> dictionary_search_query_grams('abcd')
    AND strpos('abcXbcd','abcd')=0
    AND cardinality(dictionary_search_query_grams('aaaa'))=1
    AND cardinality(dictionary_search_query_grams('abc'))=1
    AND cardinality(dictionary_search_query_grams('中'))=1
    AND cardinality(dictionary_search_query_grams('中文'))=1
    AND cardinality(dictionary_search_query_grams(''))=0
""",
                                Boolean.class))
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                """
WITH samples(value) AS (VALUES ('abc'),('aabbcc'),('abcd'),('中'),('中文'),
    ('中文词典'),('𠀀字'),('nǐhǎo'),('a%b_c'),('xin|'))
SELECT count(*) FROM samples
WHERE NOT (dictionary_search_grams(value) @> dictionary_search_query_grams(value))
""",
                                Long.class))
                .isZero();
    }

    private static void verifyIndexOutbox(JdbcTemplate jdbc, DriverManagerDataSource source) {
        var mapper = new ObjectMapper();
        var outbox =
                new com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox(jdbc, mapper);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dictionary_index_outbox", Long.class))
                .isEqualTo(2L);
        // Activation and enqueue must roll back together, even if the row was absent.
        new TransactionTemplate(new DataSourceTransactionManager(source))
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "DELETE FROM dictionary_index_outbox WHERE release_id=?",
                                    RELEASE_A);
                            jdbc.update(
                                    "UPDATE catalog_releases SET status='RETIRED' WHERE id=?",
                                    RELEASE_A);
                            jdbc.update(
                                    "UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?",
                                    RELEASE_A);
                            assertThat(
                                            jdbc.queryForObject(
                                                    "SELECT count(*) FROM dictionary_index_outbox"
                                                            + " WHERE release_id=?",
                                                    Long.class,
                                                    RELEASE_A))
                                    .isEqualTo(1L);
                            status.setRollbackOnly();
                        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dictionary_index_outbox", Long.class))
                .isEqualTo(2L);
        var first = outbox.claim().orElseThrow();
        var second = outbox.claim().orElseThrow();
        assertThat(first.release()).isNotEqualTo(second.release());
        assertThat(outbox.claim()).isEmpty();
        assertThat(outbox.page(first, null)).hasSize((int) (first.words() + first.characters()));
        jdbc.update(
                "UPDATE dictionary_index_outbox SET lease_until=now()-interval '1 second' WHERE"
                        + " release_id=?",
                first.release());
        var retry = outbox.claim().orElseThrow();
        assertThat(retry.release()).isEqualTo(first.release());
        assertThat(retry.token()).isNotEqualTo(first.token());
        assertThat(outbox.complete(first, "stale", first.words() + first.characters(), DIGEST))
                .isFalse();
        outbox.fail(first, "STALE");
        assertThat(outbox.eligible(retry)).isTrue();
        outbox.fail(retry, "TEST_RETRY");
        outbox.fail(second, "TEST_RETRY");
        assertThat(outbox.claim()).isEmpty();
        jdbc.update(
                "UPDATE dictionary_index_outbox SET attempts=5,state='DEAD' WHERE release_id=?",
                first.release());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT replay_dictionary_index(?)",
                                Boolean.class,
                                first.release()))
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT replay_dictionary_index(?)",
                                Boolean.class,
                                first.release()))
                .isFalse();
        jdbc.update("UPDATE dictionary_index_outbox SET available_at=now() WHERE state='PENDING'");
        if (Boolean.getBoolean("r0712.live")) {
            var worker =
                    new com.laoban.catalog.infrastructure.search.DictionaryIndexWorker(
                            outbox, mapper, "http://127.0.0.1:19210", "");
            var unavailable =
                    new com.laoban.catalog.infrastructure.search.DictionaryIndexWorker(
                            outbox, mapper, "http://127.0.0.1:1", "");
            unavailable.poll();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM dictionary_index_outbox WHERE"
                                        + " state='PENDING' AND last_error='INDEX_BUILD_FAILED'",
                                    Long.class))
                    .isEqualTo(1L);
            jdbc.update(
                    "UPDATE dictionary_index_outbox SET available_at=now() WHERE state='PENDING'");
            worker.poll();
            worker.poll();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM dictionary_index_outbox WHERE"
                                            + " state='READY' AND manifest_sha256 IS NOT NULL",
                                    Long.class))
                    .isEqualTo(2L);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT sum(document_count) FROM dictionary_index_outbox",
                                    Long.class))
                    .isEqualTo(6L);
            String previous =
                    jdbc.queryForObject(
                            "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?",
                            String.class,
                            RELEASE_A);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT rebuild_dictionary_index(?)", Boolean.class, RELEASE_A))
                    .isTrue();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                    String.class,
                                    RELEASE_A))
                    .isEqualTo("PENDING");
            worker.poll();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT index_name FROM dictionary_index_outbox WHERE"
                                            + " release_id=? AND state='READY'",
                                    String.class,
                                    RELEASE_A))
                    .isNotEqualTo(previous);
            System.out.println(
                    "R0712_LIVE verified two sealed generations, outage retry and reindex");
            com.laoban.catalog.infrastructure.persistence.ElasticsearchRankedSearchTest.verifyLive(
                    jdbc, mapper, RELEASE_A, RELEASE_B, TOPIC_A);
        }
    }

    private static void seedV25(JdbcTemplate jdbc) {
        jdbc.update(
                """
INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at)
VALUES (?,?,'fixture','ADMIN','ACTIVE',now())
""",
                ACTOR,
                ACTOR + "@example.test");
        jdbc.update(
                "INSERT INTO curriculums(id,name,version) VALUES (?,'Synthetic search','1')",
                CURRICULUM);
        jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?,'星')", CHARACTER);
        jdbc.update(
                """
INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
VALUES (?,1,'[{"pinyin":"xīng","meaningVi":"Synthetic reading"},{"pinyin":"xìng","meaningVi":"Alternate reading"}]'::jsonb,'Fixture star character',?)
""",
                CHARACTER,
                ACTOR);

        for (UUID id : List.of(SHARED, STAR, MELON, NOODLES)) {
            jdbc.update("INSERT INTO words(id) VALUES (?)", id);
        }
        revision(jdbc, SHARED, 1, "哪儿", "哪兒", "nǎr", "Fixture tie alpha");
        revision(jdbc, SHARED, 2, "哪儿", "哪兒", "nǎr", "alpha Fixture tie beta");
        revision(jdbc, STAR, 1, "星", "星", "xīng", "Fixture tie star");
        revision(jdbc, MELON, 1, "西瓜", "", "xī guā", "Fixture tie melon");
        revision(jdbc, NOODLES, 1, "面条儿", "麵條兒", "miàn tiáor", "Fixture tie noodles");
        jdbc.update(
                """
INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
VALUES (?,1,0,?,1,'xīng')
""",
                STAR,
                CHARACTER);

        startRelease(jdbc, LEVEL_A, RELEASE_A, 1);
        member(jdbc, RELEASE_A, SHARED, 1);
        member(jdbc, RELEASE_A, STAR, 1);
        member(jdbc, RELEASE_A, MELON, 1);
        jdbc.update(
                "INSERT INTO topics(id,level_id,name,sort_order) VALUES (?,?,'Fixture topic',1)",
                TOPIC_A,
                LEVEL_A);
        jdbc.update(
                "INSERT INTO release_word_topics(release_id,level_id,word_id,topic_id) VALUES"
                        + " (?,?,?,?)",
                RELEASE_A,
                LEVEL_A,
                STAR,
                TOPIC_A);
        jdbc.update(
                "INSERT INTO"
                    + " published_topic_snapshots(release_id,level_id,topic_id,name,name_zh,description,sort_order)"
                    + " VALUES (?,?,?,'Fixture topic','','',1)",
                RELEASE_A,
                LEVEL_A,
                TOPIC_A);
        jdbc.update(
                "INSERT INTO"
                    + " release_character_revisions(release_id,character_id,character_revision_no)"
                    + " VALUES (?,?,1)",
                RELEASE_A,
                CHARACTER);
        sealAndActivate(jdbc, RELEASE_A, 3, 1, 1);

        startRelease(jdbc, LEVEL_B, RELEASE_B, 2);
        member(jdbc, RELEASE_B, SHARED, 2);
        member(jdbc, RELEASE_B, NOODLES, 1);
        sealAndActivate(jdbc, RELEASE_B, 2, 0, 0);
    }

    private static void revision(
            JdbcTemplate jdbc,
            UUID id,
            int version,
            String hanzi,
            String traditional,
            String pinyin,
            String meaning) {
        jdbc.update(
                """
INSERT INTO word_revisions(word_id,revision_no,hanzi,traditional,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning)
VALUES (?,?,?,?,?,?,?,?,?)
""",
                id,
                version,
                hanzi,
                traditional,
                pinyin,
                meaning,
                hanzi,
                pinyin,
                meaning);
    }

    private static void startRelease(JdbcTemplate jdbc, UUID level, UUID release, int order) {
        jdbc.update(
                "INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES"
                        + " (?,?,?,'',?)",
                level,
                CURRICULUM,
                "Fixture " + order,
                order);
        jdbc.update(
                "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                        + " (?,?,'fixture-1','DRAFT')",
                release,
                level);
        jdbc.update(
                "INSERT INTO content_level_drafts(release_id,level_id,name,description,sort_order)"
                        + " VALUES (?,?,?,'',?)",
                release,
                level,
                "Fixture " + order,
                order);
        jdbc.update(
                """
INSERT INTO published_level_snapshots(release_id,level_id,curriculum_id,name,description,sort_order)
VALUES (?,?,?,?,'',?)
""",
                release,
                level,
                CURRICULUM,
                "Fixture " + order,
                order);
    }

    private static void member(JdbcTemplate jdbc, UUID release, UUID word, int revision) {
        jdbc.update(
                "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,?)",
                release,
                word,
                revision);
    }

    private static void sealAndActivate(
            JdbcTemplate jdbc, UUID release, int words, int characters, int links) {
        jdbc.update(
                """
INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,kind,sealed_by,word_count,character_count,link_count)
VALUES (?,1,?,1,'MANAGED',?,?,?,?)
""",
                release,
                DIGEST,
                ACTOR,
                words,
                characters,
                links);
        jdbc.update("UPDATE content_level_drafts SET closed_at=now() WHERE release_id=?", release);
        rights(jdbc, release, "CLEARED");
        jdbc.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?", release);
    }

    private static void rights(JdbcTemplate jdbc, UUID release, String status) {
        rights(jdbc, release, status, DIGEST);
    }

    private static void rights(JdbcTemplate jdbc, UUID release, String status, String digest) {
        jdbc.update(
                """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,evidence_reference,reason,actor_id)
VALUES (?,?,?,?,'synthetic fixture','test',?)
""",
                UUID.randomUUID(),
                release,
                digest,
                status,
                ACTOR);
    }
}
