package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

public class ElasticsearchRankedSearchTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID RELEASE = UUID.randomUUID();
    private static final UUID LEVEL = UUID.randomUUID();
    private static final UUID ENTITY = UUID.randomUUID();
    private static final String DIGEST = "a".repeat(64);
    private static final String INDEX = "laoban-dict-v1-" + RELEASE + "-" + UUID.randomUUID();
    private static final ElasticsearchRankedSearch.Manifest M =
            new ElasticsearchRankedSearch.Manifest(RELEASE, LEVEL, DIGEST, INDEX, 3, 1);

    @Test
    void exactScopeAndBoundedPagination() {
        var q = new CatalogSearch("*?\\", LEVEL, UUID.randomUUID(), 0, 20, RELEASE);
        var body = JSON.valueToTree(ElasticsearchRankedSearch.queryBody(q, "ALL", M));
        assertThat(body.path("track_total_hits").asBoolean()).isTrue();
        assertThat(body.path("query").path("bool").path("filter").size()).isEqualTo(7);
        assertThat(body.path("sort").size()).isEqualTo(3);
        assertThat(
                        ElasticsearchRankedSearch.supported(
                                new CatalogSearch("a", null, null, 499, 20, RELEASE), "ALL"))
                .isTrue();
        assertThat(
                        ElasticsearchRankedSearch.supported(
                                new CatalogSearch("a", null, null, 500, 20, RELEASE), "ALL"))
                .isFalse();
        assertThat(
                        ElasticsearchRankedSearch.supported(
                                new CatalogSearch("a", null, null, 0, 20), "ALL"))
                .isFalse();
        assertThat(
                        ElasticsearchRankedSearch.supported(
                                new CatalogSearch("", null, null, 0, 20, RELEASE), "ALL"))
                .isFalse();
    }

    @Test
    void validatesExactEmptyPageAndRejectsPartialResponses() throws Exception {
        var q = new CatalogSearch("星", null, null, 1, 1, RELEASE);
        var result =
                JSON.readTree(
                        """
{"timed_out":false,"_shards":{"failed":0,"total":1,"successful":1},"hits":{"total":{"relation":"eq","value":1},"hits":[]}}
""");
        assertThat(ElasticsearchRankedSearch.parse(result, q, "ALL", M).total()).isEqualTo(1);
        assertThat(ElasticsearchRankedSearch.parse(result, q, "ALL", M).hits()).isEmpty();
        var wrong = result.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) wrong.path("hits").path("total"))
                .put("relation", "gte");
        assertThatThrownBy(() -> ElasticsearchRankedSearch.parse(wrong, q, "ALL", M))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(
                        () ->
                                ElasticsearchRankedSearch.parse(
                                        result,
                                        new CatalogSearch("星", null, null, 0, 1, RELEASE),
                                        "ALL",
                                        M))
                .isInstanceOf(RuntimeException.class);
    }

    /**
     * Invoked by the real PostgreSQL/ES integration fixture; direct adapter calls prove no silent
     * fallback.
     */
    public static void verifyLive(
            JdbcTemplate jdbc, ObjectMapper json, UUID releaseA, UUID releaseB, UUID topic) {
        var es = new ElasticsearchRankedSearch(jdbc, json, "http://127.0.0.1:19210", "");
        var sql = new JdbcDictionaryRepository(jdbc, json);
        var routed = new JdbcDictionaryRepository(jdbc, json, es);
        for (String keyword :
                List.of(
                        "星",
                        "xīng",
                        "xing1",
                        "哪兒",
                        "na3r",
                        "Fixture",
                        "*",
                        "?",
                        "\\",
                        "zznotfound")) {
            for (String type : List.of("ALL", "WORD", "CHARACTER")) {
                for (int page : List.of(0, 1, 3)) {
                    var q = new CatalogSearch(keyword, null, null, page, 1, releaseA);
                    var expected = sql.search(q, type);
                    var actual = es.trySearch(q, type).orElseThrow();
                    assertThat(actual.total()).isEqualTo(expected.totalElements());
                    assertThat(actual.items().stream().map(JdbcRankedSearch.Hit::item).toList())
                            .isEqualTo(expected.items());
                    assertThat(routed.search(q, type)).isEqualTo(expected);
                }
            }
        }
        var scoped = new CatalogSearch("Fixture", null, topic, 0, 20, releaseA);
        assertThat(es.trySearch(scoped, "ALL")).isPresent();
        assertThat(routed.search(scoped, "ALL")).isEqualTo(sql.search(scoped, "ALL"));
        assertThat(routed.characters(scoped)).isEqualTo(sql.characters(scoped));
        var catalog = new JdbcCatalogRepository(jdbc, json, routed);
        var catalogSql = new JdbcCatalogRepository(jdbc, json, sql);
        // This fixture is not a Spring Boot context. Attach a real test registry so that
        // the composite counter cannot silently become a no-op.
        var registry = new SimpleMeterRegistry();
        Metrics.addRegistry(registry);
        try {
            var counter =
                    registry.counter("laoban.dictionary.search.route", "outcome", "es_success");
            double before = counter.count();
            var expectedWords = catalogSql.words(scoped);
            assertThat(counter.count()).isEqualTo(before);
            assertThat(catalog.words(scoped)).isEqualTo(expectedWords);
            assertThat(counter.count() - before).isEqualTo(1.0);
        } finally {
            Metrics.removeRegistry(registry);
            registry.close();
        }
        UUID level =
                jdbc.queryForObject(
                        "SELECT level_id FROM catalog_releases WHERE id=?", UUID.class, releaseA);
        var levelOnly = new CatalogSearch("Fixture", level, null, 0, 20);
        assertThat(es.trySearch(levelOnly, "ALL")).isPresent();
        assertThat(routed.search(levelOnly, "ALL")).isEqualTo(sql.search(levelOnly, "ALL"));
        var other = new CatalogSearch("na3r", null, null, 0, 20, releaseB);
        assertThat(es.trySearch(other, "WORD")).isPresent();
        assertThat(routed.search(other, "WORD")).isEqualTo(sql.search(other, "WORD"));
        for (var q :
                List.of(
                        new CatalogSearch("Fixture", null, null, 0, 20),
                        new CatalogSearch("Fixture", null, null, 500, 20, releaseA))) {
            assertThat(es.trySearch(q, "ALL")).isEmpty();
            assertThat(routed.search(q, "ALL")).isEqualTo(sql.search(q, "ALL"));
        }
        var unavailable = new ElasticsearchRankedSearch(jdbc, json, "http://127.0.0.1:1", "");
        assertThat(unavailable.trySearch(scoped, "ALL")).isEmpty();
        assertThat(new JdbcDictionaryRepository(jdbc, json, unavailable).search(scoped, "ALL"))
                .isEqualTo(sql.search(scoped, "ALL"));
        // A READY manifest for an invisible release never grants access.
        jdbc.update("UPDATE catalog_releases SET status='RETIRED' WHERE id=?", releaseA);
        try {
            assertThat(es.trySearch(scoped, "ALL")).isEmpty();
            assertThatThrownBy(() -> routed.search(scoped, "ALL"))
                    .isInstanceOf(CatalogException.class);
        } finally {
            jdbc.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?", releaseA);
        }
        // Retire during the network call, after initial READY lookup. A valid empty ES page
        // must still be discarded; the response cannot revive the old SQL snapshot.
        com.sun.net.httpserver.HttpServer server;
        try {
            server =
                    com.sun.net.httpserver.HttpServer.create(
                            new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext(
                "/",
                exchange -> {
                    try {
                        jdbc.update(
                                "UPDATE catalog_releases SET status='RETIRED' WHERE id=?",
                                releaseA);
                        byte[] payload =
                                ("""
{"timed_out":false,"_shards":{"failed":0,"total":1,"successful":1},"hits":{"total":{"relation":"eq","value":0},"hits":[]}}
""")
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        exchange.getRequestBody().readAllBytes();
                        exchange.sendResponseHeaders(200, payload.length);
                        exchange.getResponseBody().write(payload);
                    } finally {
                        exchange.close();
                    }
                });
        server.start();
        try {
            var racing =
                    new ElasticsearchRankedSearch(
                            jdbc, json, "http://127.0.0.1:" + server.getAddress().getPort(), "");
            assertThat(
                            racing.trySearch(
                                    new CatalogSearch("zznotfound", null, null, 0, 20, releaseA),
                                    "ALL"))
                    .isEmpty();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT status FROM catalog_releases WHERE id=?",
                                    String.class,
                                    releaseA))
                    .isEqualTo("RETIRED");
        } finally {
            server.stop(0);
            jdbc.update("UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?", releaseA);
        }
        // Delete exactly the disposable generation and verify CAS withdrawal, SQL fallback,
        // then worker recovery with a new generation.
        String missing =
                jdbc.queryForObject(
                        "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?",
                        String.class,
                        releaseA);
        try {
            var response =
                    java.net.http.HttpClient.newHttpClient()
                            .send(
                                    java.net.http.HttpRequest.newBuilder(
                                                    java.net.URI.create(
                                                            "http://127.0.0.1:19210/" + missing))
                                            .DELETE()
                                            .build(),
                                    java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        assertThat(es.trySearch(scoped, "ALL")).isEmpty();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                String.class,
                                releaseA))
                .isEqualTo("PENDING");
        assertThat(routed.search(scoped, "ALL")).isEqualTo(sql.search(scoped, "ALL"));
        var worker =
                new com.laoban.catalog.infrastructure.search.DictionaryIndexWorker(
                        new com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox(
                                jdbc, json),
                        json,
                        "http://127.0.0.1:19210",
                        "");
        worker.poll();
        assertThat(es.trySearch(scoped, "ALL")).isPresent();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?",
                                String.class,
                                releaseA))
                .isNotEqualTo(missing);
        worker.reconcile();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM dictionary_index_outbox WHERE state='READY'",
                                Long.class))
                .isEqualTo(2L);
        // A writable generation is no longer an immutable verified generation.
        String drift =
                jdbc.queryForObject(
                        "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?",
                        String.class,
                        releaseA);
        try {
            var response =
                    java.net.http.HttpClient.newHttpClient()
                            .send(
                                    java.net.http.HttpRequest.newBuilder(
                                                    java.net.URI.create(
                                                            "http://127.0.0.1:19210/"
                                                                    + drift
                                                                    + "/_settings"))
                                            .header("Content-Type", "application/json")
                                            .PUT(
                                                    java.net.http.HttpRequest.BodyPublishers
                                                            .ofString(
                                                                    "{\"index.blocks.write\":false}"))
                                            .build(),
                                    java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        worker.reconcile();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                String.class,
                                releaseA))
                .isEqualTo("PENDING");
        worker.poll();
        assertThat(es.trySearch(scoped, "ALL")).isPresent();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?",
                                String.class,
                                releaseA))
                .isNotEqualTo(drift);
        System.out.println(
                "R0715_LIVE fresh visibility, missing index fallback, rebuild and reconciliation");
        System.out.println(
                "R0713_LIVE direct adapter parity, topic, fallback, exact empty pages and retired"
                        + " isolation");
    }
}
