package com.laoban.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.infrastructure.persistence.JdbcDictionaryRepository;
import com.laoban.catalog.infrastructure.persistence.JdbcReleaseSearchProjection;
import com.laoban.release.infrastructure.persistence.JdbcReleaseCommandRepository;
import com.zaxxer.hikari.HikariDataSource;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

/** Opt-in benchmark. Not selected by the ordinary Surefire test-name patterns. */
@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"identity.enabled=true", "server.address=127.0.0.1"})
@ActiveProfiles("prod")
@Import(RequestSqlProbeConfiguration.class)
class CatalogPerformanceBenchmark {
    @Container
    static final PostgreSQLContainer<?> db =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withCommand(
                            "postgres",
                            "-c",
                            "shared_preload_libraries=pg_stat_statements",
                            "-c",
                            "pg_stat_statements.track=top");

    static {
        if (Boolean.getBoolean("r4.resources")) {
            long memory = Long.getLong("r4.dbMemoryMiB", 1024L) * 1024 * 1024;
            long cpus = Long.getLong("r4.dbCpus", 1L);
            db.withCreateContainerCmdModifier(
                    cmd ->
                            cmd.getHostConfig()
                                    .withMemory(memory)
                                    .withMemorySwap(memory)
                                    .withCpuPeriod(100000L)
                                    .withCpuQuota(cpus * 100000L));
        }
    }

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", db::getJdbcUrl);
        registry.add("DB_USERNAME", db::getUsername);
        registry.add("DB_PASSWORD", db::getPassword);
        registry.add("search.index.reader.enabled", () -> Boolean.getBoolean("r0716.paired"));
        registry.add(
                "search.index.reader.url",
                () ->
                        (Boolean.getBoolean("r4.sustained") || Boolean.getBoolean("r5.mvp"))
                                ? "http://127.0.0.1:19211"
                                : "http://127.0.0.1:19210");
        registry.add("search.index.worker.enabled", () -> false);
        registry.add("search.sql.max-cold-in-flight", () -> Integer.getInteger("r4.coldLimit", 0));
        registry.add("search.sql.early-admission", () -> Boolean.getBoolean("r4.earlyAdmission"));
        registry.add("search.sql.cold-wait-ms", () -> Integer.getInteger("r4.waitMs", 0));
        registry.add("search.sql.cold-max-waiters", () -> Integer.getInteger("r4.maxWaiters", 0));
        registry.add("search.sql.fair-admission", () -> Boolean.getBoolean("r4.fairAdmission"));
        registry.add(
                "search.sql.scoped-work-mem-mib", () -> Integer.getInteger("r4.workMemMiB", 0));
        registry.add("search.sql.scoped-exists-guard", () -> Boolean.getBoolean("r4.existsGuard"));
        registry.add("search.sql.page-window-enabled", () -> Boolean.getBoolean("r4.pageWindow"));
        registry.add(
                "search.sql.single-flight-enabled", () -> Boolean.getBoolean("r4.singleFlight"));
        registry.add("search.sql.adaptive-cache", () -> Boolean.getBoolean("r4.adaptiveCache"));
        registry.add(
                "r4.sql-count.enabled",
                () -> Boolean.getBoolean("r4.mixed") || Boolean.getBoolean("r5.mvp"));
        registry.add(
                "spring.datasource.hikari.maximum-pool-size",
                () -> Integer.getInteger("r07.poolSize", 5));
        registry.add(
                "spring.datasource.hikari.minimum-idle",
                () -> Integer.getInteger("r07.poolSize", 5));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource source;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @Autowired MeterRegistry meters;

    @Autowired(required = false)
    RequestSqlProbe sqlProbe;

    @LocalServerPort int port;

    private final UUID actor = UUID.randomUUID();
    private final UUID curriculum = UUID.randomUUID();
    private final UUID level = UUID.randomUUID();
    private final UUID release = UUID.randomUUID();
    private final String digest = "a".repeat(64);

    private record Fixture(
            UUID word,
            UUID character,
            long links,
            long projectionMillis,
            long keyCount,
            long insertStatements,
            long insertedRows,
            long activationMillis) {}

    private record Scenario(String name, String path, int sqlBudget, int p95Target) {}

    private record Sample(long nanos, int status, int bytes, String failure) {}

    private record PoolSnapshot(
            long acquires, double acquireMs, long usages, double usageMs, double timeouts) {}

    private record PoolPoint(int active, int idle, int pending, int total) {}

    private record DbResources(Long cpuNanos, Long memoryBytes) {}

    @Test
    void measureSyntheticCatalog() throws Exception {
        int words = Integer.getInteger("r07.words", 0);
        assertThat(words).isIn(504, 10000, 50000);
        int chars = words == 504 ? 300 : words == 10000 ? 1000 : 5000;
        int warm = Integer.getInteger("r07.warm", 30);
        int seconds = Integer.getInteger("r07.seconds", 120);
        assertThat(warm).isBetween(0, 120);
        assertThat(seconds).isBetween(1, 120);
        boolean poolSweep = Boolean.getBoolean("r07.poolSweep");
        var pool = source.unwrap(HikariDataSource.class);
        int poolSize = Integer.getInteger("r07.poolSize", 5);
        assertThat(poolSize).isIn(5, 10, 15, 20);
        assertThat(pool.getMaximumPoolSize()).isEqualTo(poolSize);
        assertThat(pool.getMinimumIdle()).isEqualTo(poolSize);
        if (poolSweep) {
            assertThat(words).isEqualTo(50000);
        }
        jdbc.execute("CREATE EXTENSION pg_stat_statements");
        // Diagnostic extension and policy override are confined to this disposable database.
        jdbc.execute("CREATE EXTENSION pgstattuple");
        boolean compareFastUpdate = Boolean.getBoolean("r07.ginFastUpdate");
        if (compareFastUpdate) {
            jdbc.execute("ALTER INDEX dictionary_search_grams_idx SET (fastupdate=on)");
        }
        var fixture = seed(words, chars);
        if (Boolean.getBoolean("r5.mvp")) {
            assertThat(words).isEqualTo(504);
            assertThat(chars).isEqualTo(300);
            assertThat(fixture.links()).isEqualTo(828L);
            jdbc.execute("ANALYZE");
            measureMvp(pool, fixture);
            return;
        }
        if (Boolean.getBoolean("r4.mixed")) {
            if (Boolean.getBoolean("r4.extendedStats")) configureCardinalityStats();
            jdbc.execute("ANALYZE");
            measureR4Mixed(words, pool, fixture);
            return;
        }
        if (Boolean.getBoolean("r0716.paired")) {
            jdbc.execute("ANALYZE");
            measurePaired(words, chars, warm, seconds, pool, fixture);
            return;
        }
        var ginAfterBuild = ginStats();
        jdbc.execute("ANALYZE");
        var ginAfterAnalyze = ginStats();
        if (!compareFastUpdate) {
            assertThat(ginAfterBuild.get("pending_tuples")).isEqualTo(0L);
            assertThat(ginAfterAnalyze.get("pending_tuples")).isEqualTo(0L);
        }
        System.out.println(
                "R0703_GIN "
                        + words
                        + " "
                        + json.writeValueAsString(
                                Map.of(
                                        "fastupdate",
                                        compareFastUpdate,
                                        "buildMs",
                                        fixture.projectionMillis(),
                                        "afterBuild",
                                        ginAfterBuild,
                                        "afterAnalyze",
                                        ginAfterAnalyze)));
        var out = new LinkedHashMap<String, Object>();
        out.put("datasetWords", words);
        out.put("datasetCharacters", chars);
        out.put("links", fixture.links());
        out.put(
                "scope",
                "synthetic sealed read model; no media objects or application publish validation");
        out.put("mode", warm == 30 && seconds == 120 ? "FULL" : "SCREENING");
        out.put("sha", System.getenv().getOrDefault("R07_SOURCE_SHA", "local-record-sha"));
        out.put("postgres", jdbc.queryForObject("SELECT version()", String.class));
        out.put("java", System.getProperty("java.version"));
        out.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        out.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        out.put("maxJvmHeapBytes", Runtime.getRuntime().maxMemory());
        out.put("poolSize", poolSize);
        out.put("poolSweep", poolSweep);
        out.put("poolMinIdle", pool.getMinimumIdle());
        out.put("poolConnectionTimeoutMs", pool.getConnectionTimeout());
        out.put("dbMaxConnections", jdbc.queryForObject("SHOW max_connections", Integer.class));
        out.put("dbCpuQuota", dbFile("/sys/fs/cgroup/cpu.max"));
        out.put("dbMemoryLimit", dbFile("/sys/fs/cgroup/memory.max"));
        out.put("warmupSeconds", warm);
        out.put("steadySeconds", seconds);
        out.put("projectionBuildMs", fixture.projectionMillis());
        out.put("projectionKeyCount", fixture.keyCount());
        out.put("projectionInsertStatements", fixture.insertStatements());
        out.put("projectionInsertedRows", fixture.insertedRows());
        out.put("activationMs", fixture.activationMillis());
        System.out.println(
                "R0704_BUILD "
                        + words
                        + " "
                        + json.writeValueAsString(
                                Map.of(
                                        "buildMs",
                                        fixture.projectionMillis(),
                                        "keyCount",
                                        fixture.keyCount(),
                                        "insertStatements",
                                        fixture.insertStatements(),
                                        "insertedRows",
                                        fixture.insertedRows(),
                                        "activationMs",
                                        fixture.activationMillis(),
                                        "fastupdate",
                                        compareFastUpdate)));
        out.put("ginFastUpdate", compareFastUpdate);
        out.put("ginAfterBuild", ginAfterBuild);
        out.put("ginAfterAnalyze", ginAfterAnalyze);
        out.put(
                "databaseBytes",
                jdbc.queryForObject("SELECT pg_database_size(current_database())", Long.class));
        out.put(
                "projectionBytes",
                jdbc.queryForObject(
                        "SELECT pg_total_relation_size('dictionary_search_keys')", Long.class));
        out.put(
                "ginIndexBytes",
                jdbc.queryForObject(
                        "SELECT pg_relation_size('dictionary_search_grams_idx')", Long.class));

        String scope = "releaseId=" + release;
        String selective = "/api/v1/search?keyword=needleunique&" + scope;
        String broad = "/api/v1/search?keyword=common&" + scope;
        String single = "/api/v1/search?keyword=a&" + scope;
        String missing = "/api/v1/search?keyword=absenttokenxyz&" + scope;
        var scenarios =
                List.of(
                        new Scenario("searchSelective", selective, 5, 200),
                        new Scenario("searchBroad", broad, 5, 200),
                        new Scenario("searchSingleLetter", single, 5, 200),
                        new Scenario("searchMissing", missing, 5, 200),
                        new Scenario("searchDeep", broad + "&page=" + (words / 40), 5, 200),
                        new Scenario("browse", "/api/v1/words?" + scope, 5, 0),
                        new Scenario(
                                "wordDetail",
                                "/api/v1/words/" + fixture.word() + "?" + scope,
                                8,
                                150),
                        new Scenario(
                                "characterDetail",
                                "/api/v1/characters/" + fixture.character() + "?" + scope,
                                8,
                                150),
                        new Scenario(
                                "reverse",
                                "/api/v1/characters/" + fixture.character() + "/words?" + scope,
                                5,
                                0));
        var client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .version(HttpClient.Version.HTTP_1_1)
                        .build();

        // Preflight confirms exactly the selected dataset, not an accidental empty or demo release.
        var active = json.readTree(send(client, "/api/v1/levels/" + level + "/release").body());
        assertThat(active.path("id").asText()).isEqualTo(release.toString());
        assertThat(active.path("counts").path("words").asInt()).isEqualTo(words);
        assertThat(active.path("counts").path("characters").asInt()).isEqualTo(chars);
        assertThat(json.readTree(send(client, selective).body()).path("totalElements").asLong())
                .isEqualTo(1);
        assertThat(json.readTree(send(client, broad).body()).path("totalElements").asLong())
                .isEqualTo(words - 1);
        assertThat(json.readTree(send(client, missing).body()).path("totalElements").asLong())
                .isZero();
        assertBroadPageOracle(client, broad, words);
        assertSingleLetterOracle(client, single, words, chars);

        var plans = new LinkedHashMap<String, JsonNode>();
        for (String term : List.of("needleunique", "common", "a", "absenttokenxyz")) {
            plans.put(term, explain(term, 0));
        }
        plans.put("deep", explain("common", words / 40));
        out.put("rankedQueryPlans", plans);
        out.put("rankedQueryPlanSummaries", summarizePlans(words, plans));
        out.put("ginBeforeHttpLoad", ginStats());
        if (!poolSweep) {
            out.put("adminHistory", measureAdminHistory());
        }
        awaitFullPool(pool);
        var results = new ArrayList<Map<String, Object>>();
        for (Scenario scenario : scenarios) {
            if (poolSweep
                    && !List.of(
                                    "searchSelective",
                                    "searchBroad",
                                    "searchSingleLetter",
                                    "searchDeep",
                                    "wordDetail")
                            .contains(scenario.name())) {
                continue;
            }
            assertThat(send(client, scenario.path()).statusCode())
                    .as(scenario.name())
                    .isEqualTo(200);
            for (int workers : poolSweep ? List.of(20) : List.of(1, 20)) {
                if (warm > 0) {
                    load(client, scenario.path(), workers, warm);
                }
                awaitIdle(pool);
                resetStats();
                DbResources dbBefore = dbResources();
                PoolSnapshot poolBefore = poolSnapshot(pool);
                long cpuBefore = processCpu();
                long heapBefore =
                        ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
                List<PoolPoint> points = new ArrayList<>();
                var sampler = Executors.newSingleThreadScheduledExecutor();
                long start = System.nanoTime();
                List<Sample> samples;
                double elapsed;
                try {
                    sampler.scheduleAtFixedRate(
                            () -> points.add(poolPoint(pool)), 0, 50, TimeUnit.MILLISECONDS);
                    samples = load(client, scenario.path(), workers, seconds);
                    elapsed = (System.nanoTime() - start) / 1e9;
                } finally {
                    sampler.shutdownNow();
                    assertThat(sampler.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
                }
                long drainStart = System.nanoTime();
                awaitIdle(pool);
                double drainMs = (System.nanoTime() - drainStart) / 1e6;
                PoolSnapshot poolAfter = poolSnapshot(pool);
                DbResources dbAfter = dbResources();
                long calls = selectCalls();
                var result =
                        summarize(
                                scenario,
                                workers,
                                elapsed,
                                samples,
                                calls,
                                processCpu() - cpuBefore,
                                heapBefore);
                result.put("poolSize", poolSize);
                result.put("poolMetrics", poolMetrics(poolBefore, poolAfter, points));
                result.put("postLoadDrainMs", drainMs);
                result.put("dbSqlExecutionMs", sqlExecutionMs());
                result.put(
                        "dbCpuSeconds",
                        dbBefore.cpuNanos() == null || dbAfter.cpuNanos() == null
                                ? null
                                : (dbAfter.cpuNanos() - dbBefore.cpuNanos()) / 1e9);
                result.put("dbMemoryBeforeBytes", dbBefore.memoryBytes());
                result.put("dbMemoryAfterBytes", dbAfter.memoryBytes());
                results.add(result);
                if (poolSweep) {
                    System.out.println(
                            "R0706_POOL " + poolSize + " " + json.writeValueAsString(result));
                }
                System.out.println("R07_RESULT " + words + " " + json.writeValueAsString(result));
            }
        }
        out.put("measurements", results);
        out.put("ginAfterHttpLoad", ginStats());
        Path output =
                Path.of(
                        "target",
                        "r07",
                        "catalog-"
                                + words
                                + (poolSweep || poolSize != 5 ? "-pool-" + poolSize : "")
                                + (compareFastUpdate ? "-fastupdate-on" : "")
                                + ".json");
        Files.createDirectories(output.getParent());
        json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), out);
        assertThat(results).hasSize(poolSweep ? 5 : scenarios.size() * 2);
        // Measurement is not a latency assertion; failed targets must remain visible in the report.
    }

    /** Same database, fixture, HTTP server, pool, container budget and runner for both modes. */
    private record MixedSample(
            String kind,
            int page,
            String keyword,
            String segment,
            int status,
            long nanos,
            byte[] body,
            RequestSqlProbe.Counts sql) {}

    private record MeasuredResponse(HttpResponse<byte[]> response, RequestSqlProbe.Counts sql) {}

    private MeasuredResponse sendMeasured(HttpClient client, String path) throws Exception {
        var ticket = sqlProbe.register();
        try {
            var response =
                    client.send(
                            HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                                    .header(RequestSqlProbe.HEADER, ticket.token())
                                    .timeout(Duration.ofSeconds(10))
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            return new MeasuredResponse(response, sqlProbe.await(ticket));
        } finally {
            sqlProbe.discard(ticket);
        }
    }

    private Map<String, Object> sqlSummary(List<RequestSqlProbe.Counts> counts, int reference) {
        assertThat(counts).isNotEmpty();
        var executions = counts.stream().map(RequestSqlProbe.Counts::executions).sorted().toList();
        var selects = counts.stream().map(RequestSqlProbe.Counts::selectCalls).sorted().toList();
        long above = selects.stream().filter(n -> n > reference).count();
        return Map.of(
                "requests", counts.size(),
                "maxExecutions", executions.getLast(),
                "maxSelectCalls", selects.getLast(),
                "p95SelectCalls", selects.get((int) Math.ceil(selects.size() * .95) - 1),
                "selectReference", reference,
                "aboveReference", above,
                "referenceVerdict", above == 0 ? "WITHIN_REFERENCE" : "OVER_REFERENCE",
                "batchExecutions",
                        counts.stream().mapToLong(RequestSqlProbe.Counts::batchExecutions).sum());
    }

    private Map<String, Object> measureSqlControls(
            HttpClient client, Fixture fixture, String global) throws Exception {
        String scope = "releaseId=" + release + "&size=20";
        var scenarios =
                List.of(
                        new Scenario("global", global, 5, 0),
                        new Scenario(
                                "selective", "/api/v1/search?keyword=needleunique&" + scope, 5, 0),
                        new Scenario("broad", "/api/v1/search?keyword=common&" + scope, 5, 0),
                        new Scenario(
                                "missing", "/api/v1/search?keyword=absenttokenxyz&" + scope, 5, 0),
                        new Scenario("browse", "/api/v1/words?" + scope, 5, 0),
                        new Scenario("wordsBroad", "/api/v1/words?keyword=common&" + scope, 5, 0),
                        new Scenario(
                                "wordDetail",
                                "/api/v1/words/" + fixture.word() + "?" + scope,
                                8,
                                0),
                        new Scenario(
                                "characterDetail",
                                "/api/v1/characters/" + fixture.character() + "?" + scope,
                                8,
                                0),
                        new Scenario(
                                "reverse",
                                "/api/v1/characters/" + fixture.character() + "/words?" + scope,
                                5,
                                0));
        var result = new LinkedHashMap<String, Object>();
        for (var scenario : scenarios) {
            var response = sendMeasured(client, scenario.path());
            assertThat(response.response().statusCode()).isEqualTo(200);
            result.put(scenario.name(), sqlSummary(List.of(response.sql()), scenario.sqlBudget()));
        }
        return result;
    }

    private void measureR4Mixed(int words, HikariDataSource pool, Fixture fixture)
            throws Exception {
        assertThat(words).isIn(10000, 50000);
        assertThat(Boolean.getBoolean("r0716.paired")).isTrue();
        int coldLimit = Integer.getInteger("r4.coldLimit", 0);
        int waitMs = Integer.getInteger("r4.waitMs", 0);
        int maxWaiters = Integer.getInteger("r4.maxWaiters", 0);
        boolean capacity = Boolean.getBoolean("r4.capacity");
        if (capacity) {
            assertThat(words).isEqualTo(50000);
            assertThat(coldLimit).isIn(2, 3, 4);
            assertThat(waitMs).isIn(0, 250, 500);
            assertThat(maxWaiters).isEqualTo(waitMs == 0 ? 0 : 16);
            assertThat(Boolean.getBoolean("r4.earlyAdmission")).isTrue();
            assertThat(Boolean.getBoolean("r4.resources")).isTrue();
            assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
        } else {
            assertThat(coldLimit).isEqualTo(2);
            assertThat(waitMs).isZero();
            assertThat(maxWaiters).isZero();
        }
        boolean resources = Boolean.getBoolean("r4.resources");
        if (resources) {
            assertThat(pool.getMaximumPoolSize()).isIn(5, 10);
        } else {
            assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
        }
        var client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .version(HttpClient.Version.HTTP_1_1)
                        .build();
        assertThat(esRequest(client, "GET", "/").path("cluster_name").asText())
                .isEqualTo("laoban-r0710-spike");
        String global = "/api/v1/search?keyword=common&size=20";
        String detail = "/api/v1/words/" + fixture.word() + "?releaseId=" + release;
        var report = new LinkedHashMap<String, Object>();
        Path output = Path.of("target", "r4", "mixed-" + words + ".json");
        Files.createDirectories(output.getParent());
        assertThat(Files.exists(output)).isFalse();
        report.put("sha", System.getenv().getOrDefault("R07_SOURCE_SHA", "local-record-sha"));
        report.put("datasetWords", words);
        report.put("poolSize", pool.getMaximumPoolSize());
        report.put("coldLimit", coldLimit);
        report.put("waitMs", waitMs);
        report.put("maxWaiters", maxWaiters);
        report.put("capacityExperiment", capacity);
        boolean early = Boolean.getBoolean("r4.earlyAdmission");
        int waves = Integer.getInteger("r4.waves", 5);
        boolean sustained = Boolean.getBoolean("r4.sustained");
        String fault = System.getProperty("r4.fault", "missing");
        if (sustained) {
            assertThat(capacity).isTrue();
            assertThat(waves).isEqualTo(120);
            assertThat(fault).isIn("missing", "transport", "slow");
        } else {
            assertThat(waves).isBetween(5, 30);
            assertThat(fault).isEqualTo("missing");
        }
        int workMemMiB = Integer.getInteger("r4.workMemMiB", 0);
        assertThat(workMemMiB).isIn(0, 8, 16);
        if (workMemMiB != 0) assertThat(sustained).isTrue();
        report.put("scopedWorkMemMiB", workMemMiB);
        boolean cardinality = Boolean.getBoolean("r4.cardinality");
        boolean existsGuard = Boolean.getBoolean("r4.existsGuard");
        boolean extendedStats = Boolean.getBoolean("r4.extendedStats");
        if (cardinality) {
            assertThat(sustained).isTrue();
            assertThat(workMemMiB).isZero();
            report.put("cardinalityExperiment", true);
            report.put("scopedExistsGuard", existsGuard);
            report.put("extendedStats", extendedStats);
            report.put("statisticsEvidence", cardinalityStats());
        } else {
            assertThat(existsGuard || extendedStats).isFalse();
        }
        boolean windowExperiment = Boolean.getBoolean("r4.windowExperiment");
        boolean pageWindow = Boolean.getBoolean("r4.pageWindow");
        boolean singleFlightExperiment = Boolean.getBoolean("r4.singleFlightExperiment");
        boolean singleFlight = Boolean.getBoolean("r4.singleFlight");
        if (singleFlightExperiment) {
            assertThat(windowExperiment && pageWindow).isTrue();
            report.put("singleFlightExperiment", true);
            report.put("singleFlightEnabled", singleFlight);
        } else {
            assertThat(singleFlight).isFalse();
        }
        if (windowExperiment) {
            assertThat(sustained && !cardinality && workMemMiB == 0).isTrue();
            report.put("windowExperiment", true);
            report.put("pageWindowEnabled", pageWindow);
        } else {
            assertThat(pageWindow).isFalse();
        }
        boolean diverse = Boolean.getBoolean("r4.diverse");
        boolean fairnessExperiment = Boolean.getBoolean("r4.fairnessExperiment");
        boolean fairAdmission = Boolean.getBoolean("r4.fairAdmission");
        if (fairnessExperiment) {
            assertThat(diverse && pageWindow && singleFlight).isTrue();
            report.put("fairnessExperiment", true);
            report.put("fairAdmission", fairAdmission);
        } else {
            assertThat(fairAdmission).isFalse();
        }
        boolean adaptiveExperiment = Boolean.getBoolean("r4.adaptiveExperiment");
        boolean adaptive = Boolean.getBoolean("r4.adaptiveCache");
        if (adaptiveExperiment) {
            assertThat(diverse && pageWindow && singleFlight).isTrue();
            report.put("adaptiveExperiment", true);
            report.put("adaptiveCache", adaptive);
        } else {
            assertThat(adaptive).isFalse();
        }
        if (diverse) {
            assertThat(windowExperiment && sustained).isTrue();
            report.put("mixedSearchExperiment", true);
        }
        report.put("sustained", sustained);
        report.put("fault", fault);
        report.put("earlyAdmission", early);
        report.put("waves", waves);
        report.put(
                "scope",
                sustained
                        ? "paced synthetic singleton release during " + fault
                        : "synthetic singleton release; cache-cold pages during missing ES index");
        report.put("perRequestMaxSql", "NOT_MEASURED");
        report.put("sqlMeasurement", "synchronous JDBC execute attempts; batch is one invocation");
        report.put(
                "sqlReferencePolicy",
                "historical mean SELECT budgets used as diagnostic max references only");
        assertThat(sqlProbe).isNotNull();
        report.put("accepted", false);
        try {
            var probeTicket = sqlProbe.register();
            try {
                sqlProbe.begin(probeTicket.token());
                try {
                    assertThat(jdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
                    assertThat(jdbc.queryForObject("SELECT ?", Integer.class, 2)).isEqualTo(2);
                } finally {
                    sqlProbe.finish(probeTicket.token());
                }
                var selfCheck = sqlProbe.await(probeTicket);
                assertThat(selfCheck).isEqualTo(new RequestSqlProbe.Counts(2, 2, 0));
                report.put("probeSelfCheck", selfCheck);
            } finally {
                sqlProbe.discard(probeTicket);
            }
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM visible_catalog_levels", Long.class))
                    .isEqualTo(1L);
            var orderedIds =
                    jdbc.queryForList(
                            "SELECT md5('r07-word-'||i)::uuid FROM generate_series(2,?::integer) i"
                                    + " ORDER BY 1",
                            UUID.class,
                            words);
            long coldStarted = System.nanoTime();
            var coldMeasured = sendMeasured(client, global);
            var cold = coldMeasured.response();
            report.put("firstColdSql", coldMeasured.sql());
            assertThat(coldMeasured.sql().executions()).isPositive();
            report.put("firstColdPageMs", (System.nanoTime() - coldStarted) / 1e6);
            assertThat(cold.statusCode()).isEqualTo(200);
            assertMixedPage(json.readTree(cold.body()), orderedIds, 0, words);
            var detailMeasured = sendMeasured(client, detail);
            var detailExpected = detailMeasured.response();
            report.put("firstDetailSql", detailMeasured.sql());
            assertThat(detailMeasured.sql().executions()).isPositive();
            assertThat(detailExpected.statusCode()).isEqualTo(200);
            var worker =
                    new com.laoban.catalog.infrastructure.search.DictionaryIndexWorker(
                            new com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox(
                                    jdbc, json),
                            json,
                            "http://127.0.0.1:19210",
                            "");
            worker.poll();
            String index =
                    jdbc.queryForObject(
                            "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?"
                                    + " AND state='READY'",
                            String.class,
                            release);
            long esBefore = route("es_success");
            var acceleratedMeasured = sendMeasured(client, global);
            var accelerated = acceleratedMeasured.response();
            report.put("acceleratedSql", acceleratedMeasured.sql());
            assertThat(accelerated.statusCode()).isEqualTo(200);
            assertThat(json.readTree(accelerated.body())).isEqualTo(json.readTree(cold.body()));
            assertThat(route("es_success") - esBefore).isEqualTo(1);
            assertThat(index).matches("laoban-dict-v1-" + release + "-[0-9a-f-]{36}");
            double remoteBefore = route("remote_or_integrity_failure");
            double circuitBefore = route("circuit_or_busy");
            esBefore = route("es_success");
            if (fault.equals("missing")) {
                esRequest(client, "DELETE", "/" + index);
            } else {
                setFault(fault);
            }
            var fallbackMeasured = sendMeasured(client, global);
            var fallback = fallbackMeasured.response();
            report.put("fallbackSql", fallbackMeasured.sql());
            assertThat(fallback.statusCode()).isEqualTo(200);
            assertThat(json.readTree(fallback.body())).isEqualTo(json.readTree(cold.body()));
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                    String.class,
                                    release))
                    .isEqualTo(fault.equals("missing") ? "PENDING" : "READY");
            awaitFullPool(pool);
            awaitIdle(pool);
            String defaultWorkMem = sustained ? pooledWorkMem(pool, null) : null;
            awaitIdle(pool);
            resetStats();
            double admittedBefore = coldAdmissionCount("admitted");
            double rejectedBefore = coldAdmissionCount("rejected");
            double earlyRejectedBefore = coldAdmissionCount("early_rejected");
            double earlyAdmittedBefore = coldAdmissionCount("early_admitted");
            var fairBefore = new LinkedHashMap<String, Double>();
            for (String outcome :
                    List.of("fair_attempt", "fair_observed_queue", "fair_interrupted")) {
                fairBefore.put(outcome, coldAdmissionCount(outcome));
            }
            var queueBefore = new LinkedHashMap<String, Double>();
            for (String outcome :
                    List.of(
                            "queued",
                            "queue_admitted",
                            "queue_timeout",
                            "queue_full",
                            "queue_interrupted")) {
                queueBefore.put(outcome, coldAdmissionCount(outcome));
            }
            var poolBefore = poolSnapshot(pool);
            var dbBefore = dbResources();
            String cpuStatBefore = sustained ? dbFile("/sys/fs/cgroup/cpu.stat") : null;
            double memoryBefore = workMemApplied();
            double windowHitsBefore = windowCount("hit");
            double windowLoadsBefore = windowCount("load");
            var flightBefore = flightCounts();
            double evictionsBefore = pageCacheCount("evicted");
            double emptyEvictionsBefore = pageCacheCount("empty_evicted");
            double oversizeBefore = pageCacheCount("oversize");
            long cpuBefore = processCpu();
            var points = new ArrayList<PoolPoint>();
            var samples = new ArrayList<MixedSample>();
            var sampler = Executors.newSingleThreadScheduledExecutor();
            long started = System.nanoTime();
            try (var executor = Executors.newFixedThreadPool(20)) {
                sampler.scheduleAtFixedRate(
                        () -> points.add(poolPoint(pool)), 0, 50, TimeUnit.MILLISECONDS);
                // Every cold page is unique; do not prewarm or discard rejected requests.
                for (int wave = 0; wave < waves; wave++) {
                    long waveStarted = System.nanoTime();
                    var ready = new CountDownLatch(20);
                    var go = new CountDownLatch(1);
                    var tasks = new ArrayList<java.util.concurrent.Future<MixedSample>>();
                    for (int i = 0; i < 20; i++) {
                        String kind = i < 16 ? "cold" : i < 18 ? "warm" : "detail";
                        var searchCase = searchCase(diverse, wave, i);
                        int page = searchCase.page();
                        String request =
                                kind.equals("detail")
                                        ? detail
                                        : searchPath(searchCase.keyword(), page);
                        tasks.add(
                                executor.submit(
                                        () -> {
                                            ready.countDown();
                                            go.await();
                                            long start = System.nanoTime();
                                            var measured = sendMeasured(client, request);
                                            var response = measured.response();
                                            return new MixedSample(
                                                    kind,
                                                    page,
                                                    searchCase.keyword(),
                                                    searchCase.segment(),
                                                    response.statusCode(),
                                                    System.nanoTime() - start,
                                                    response.body(),
                                                    measured.sql());
                                        }));
                    }
                    try {
                        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                    } finally {
                        go.countDown();
                    }
                    for (var task : tasks) samples.add(task.get(20, TimeUnit.SECONDS));
                    if (sustained) {
                        long remaining =
                                TimeUnit.SECONDS.toNanos(1) - (System.nanoTime() - waveStarted);
                        if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
                    }
                }
            } finally {
                sampler.shutdownNow();
                assertThat(sampler.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            }
            report.put("elapsedSeconds", (System.nanoTime() - started) / 1e9);
            awaitIdle(pool);
            var dbAfter = dbResources();
            report.put("aggregateSelectCalls", selectCalls());
            if (sustained) {
                report.put("dbSqlExecutionMs", sqlExecutionMs());
                report.put("defaultWorkMem", defaultWorkMem);
                double applied = workMemApplied() - memoryBefore;
                report.put("workMemApplied", applied);
                if (workMemMiB == 0) assertThat(applied).isZero();
                else assertThat(applied).isPositive();
                report.put("dbCpuStatBeforeWorkload", cpuStatBefore);
                report.put("dbCpuStatAfterWorkload", dbFile("/sys/fs/cgroup/cpu.stat"));
                report.put("sqlHotspots", sqlHotspots());
                if (singleFlightExperiment) {
                    var flightAfter = flightCounts();
                    flightBefore.forEach(
                            (key, value) -> flightAfter.compute(key, (k, v) -> v - value));
                    report.put("singleFlightCounts", flightAfter);
                }
                if (windowExperiment) {
                    double hits = windowCount("hit") - windowHitsBefore;
                    double loads = windowCount("load") - windowLoadsBefore;
                    report.put("windowHits", hits);
                    report.put("windowLoads", loads);
                    report.put("rankingCalls", rankingCalls());
                    if (pageWindow) {
                        assertThat(hits).isPositive();
                        assertThat(loads).isPositive();
                    } else {
                        assertThat(hits + loads).isZero();
                    }
                }
                if (cardinality) {
                    report.put("existsGuardCalls", scopedGuardCalls());
                    if (existsGuard) assertThat(scopedGuardCalls()).isPositive();
                    else assertThat(scopedGuardCalls()).isZero();
                }
                report.put("esSuccessDuringFault", route("es_success") - esBefore);
                assertThat(route("es_success") - esBefore).isZero();
                report.put("remoteFailures", route("remote_or_integrity_failure") - remoteBefore);
                report.put("circuitOrBusy", route("circuit_or_busy") - circuitBefore);
                if (!fault.equals("missing")) {
                    assertThat(route("remote_or_integrity_failure") - remoteBefore).isPositive();
                    assertThat(route("circuit_or_busy") - circuitBefore).isPositive();
                }
            }
            report.put("poolMetrics", poolMetrics(poolBefore, poolSnapshot(pool), points));
            report.put("jvmCpuNanos", processCpu() - cpuBefore);
            report.put("dbMemoryAfterBytes", dbAfter.memoryBytes());
            report.put(
                    "dbCpuSeconds",
                    dbBefore.cpuNanos() == null || dbAfter.cpuNanos() == null
                            ? null
                            : (dbAfter.cpuNanos() - dbBefore.cpuNanos()) / 1e9);
            report.put("admitted", coldAdmissionCount("admitted") - admittedBefore);
            report.put("rejected", coldAdmissionCount("rejected") - rejectedBefore);
            double earlyRejected = coldAdmissionCount("early_rejected") - earlyRejectedBefore;
            double earlyAdmitted = coldAdmissionCount("early_admitted") - earlyAdmittedBefore;
            report.put("earlyRejected", earlyRejected);
            report.put("earlyAdmitted", earlyAdmitted);
            var queueCounts = new LinkedHashMap<String, Double>();
            queueBefore.forEach(
                    (outcome, before) ->
                            queueCounts.put(outcome, coldAdmissionCount(outcome) - before));
            report.put("queueCounts", queueCounts);
            if (fairnessExperiment) {
                var fairCounts = new LinkedHashMap<String, Double>();
                fairBefore.forEach(
                        (outcome, before) ->
                                fairCounts.put(outcome, coldAdmissionCount(outcome) - before));
                report.put("fairCounts", fairCounts);
            }
            if (waitMs == 0) {
                assertThat(queueCounts.values()).allMatch(count -> count == 0);
            } else {
                if (!pageWindow) assertThat(queueCounts.get("queued")).isPositive();
                assertThat(queueCounts.get("queue_interrupted")).isZero();
                assertThat(queueCounts.get("queued"))
                        .isEqualTo(
                                queueCounts.get("queue_admitted")
                                        + queueCounts.get("queue_timeout"));
            }
            if (early) {
                if (!capacity) assertThat(earlyRejected).isPositive();
                assertThat(earlyAdmitted).isPositive();
            } else {
                assertThat(earlyRejected).isZero();
                assertThat(earlyAdmitted).isZero();
            }
            var groups = new LinkedHashMap<String, Object>();
            for (String kind : List.of("cold", "warm", "detail")) {
                var rows = samples.stream().filter(x -> x.kind().equals(kind)).toList();
                var durations = rows.stream().map(MixedSample::nanos).sorted().toList();
                var successful =
                        rows.stream()
                                .filter(x -> x.status() == 200)
                                .map(MixedSample::nanos)
                                .sorted()
                                .toList();
                Double successP95 = percentile(successful, .95);
                groups.put(
                        kind,
                        Map.of(
                                "attempted",
                                rows.size(),
                                "ok",
                                rows.stream().filter(x -> x.status() == 200).count(),
                                "busy",
                                rows.stream().filter(x -> x.status() == 503).count(),
                                "p95AllMs",
                                durations.get((int) Math.ceil(durations.size() * .95) - 1) / 1e6,
                                "p95SuccessMs",
                                successP95 == null ? -1.0 : successP95));
            }
            report.put("groups", groups);
            if (diverse) {
                report.put("mixedSegments", mixedSegments(samples));
                report.put("workloadEvictions", pageCacheCount("evicted") - evictionsBefore);
                report.put("workloadOversize", pageCacheCount("oversize") - oversizeBefore);
                if (adaptiveExperiment) {
                    report.put(
                            "emptyEvictions",
                            pageCacheCount("empty_evicted") - emptyEvictionsBefore);
                }
            }
            assertThat(samples).hasSize(waves * 20);
            var sqlGroups = new LinkedHashMap<String, Object>();
            for (String kind : List.of("cold", "warm", "detail")) {
                for (int status : List.of(200, 503)) {
                    var counts =
                            samples.stream()
                                    .filter(x -> x.kind().equals(kind) && x.status() == status)
                                    .map(MixedSample::sql)
                                    .toList();
                    if (!counts.isEmpty()) {
                        sqlGroups.put(
                                kind + "-" + status,
                                sqlSummary(counts, kind.equals("detail") ? 8 : 5));
                    }
                }
            }
            report.put("requestSqlGroups", sqlGroups);
            report.put(
                    "requestSqlSamples",
                    samples.stream()
                            .map(
                                    x ->
                                            Map.of(
                                                    "kind",
                                                    x.kind(),
                                                    "page",
                                                    x.page(),
                                                    "segment",
                                                    x.segment(),
                                                    "keyword",
                                                    x.keyword(),
                                                    "status",
                                                    x.status(),
                                                    "nanos",
                                                    x.nanos(),
                                                    "sql",
                                                    x.sql()))
                            .toList());
            report.put(
                    "perRequestMaxSql",
                    samples.stream().mapToLong(x -> x.sql().executions()).max().orElseThrow());
            report.put(
                    "perRequestMaxSelect",
                    samples.stream().mapToLong(x -> x.sql().selectCalls()).max().orElseThrow());
            assertThat(sqlProbe.pendingCount()).isZero();
            var baseline = new JdbcDictionaryRepository(jdbc, json, false);
            var expectedPages = new LinkedHashMap<CatalogSearch, JsonNode>();
            int parity = 0;
            for (var sample : samples) {
                var body = json.readTree(sample.body());
                if (sample.kind().equals("detail")) {
                    assertThat(sample.status()).isEqualTo(200);
                    assertThat(body).isEqualTo(json.readTree(detailExpected.body()));
                } else if (sample.status() == 200) {
                    if (diverse && !sample.keyword().equals("common")) {
                        var query =
                                new CatalogSearch(
                                        sample.keyword(), null, null, sample.page(), 20, release);
                        var expected = expectedPages.get(query);
                        if (expected == null) {
                            expected =
                                    json.readTree(
                                            json.writeValueAsString(baseline.search(query, "ALL")));
                            expectedPages.put(query, expected);
                        }
                        assertThat(body).isEqualTo(expected);
                    } else {
                        assertMixedPage(body, orderedIds, sample.page(), words);
                    }
                    parity++;
                } else {
                    assertThat(sample.kind()).isEqualTo("cold");
                    assertThat(sample.status()).isEqualTo(503);
                    assertThat(body.path("code").asText()).isEqualTo("RELEASE_UNAVAILABLE");
                }
            }
            if (diverse) report.put("mixedSearchParity", parity);
            long rejected = samples.stream().filter(x -> x.status() == 503).count();
            if (!capacity) assertThat(rejected).isPositive();
            assertThat(rejected).isLessThan(waves * 16L);
            assertThat(coldAdmissionCount("rejected") - rejectedBefore)
                    .isEqualTo((double) rejected);
            if (windowExperiment) {
                report.put("windowBoundaryCases", verifyWindowBoundaries(client, global));
            }
            if (diverse) report.put("pollutionEvidence", verifyPollution(client, adaptive));
            if (fault.equals("missing")) {
                worker.poll();
            } else {
                setFault("healthy");
            }
            esBefore = route("es_success");
            long recoveryStart = System.nanoTime();
            var recoveredMeasured = sendMeasured(client, global);
            if (sustained && !fault.equals("missing")) {
                while (route("es_success") == esBefore
                        && System.nanoTime() - recoveryStart < TimeUnit.SECONDS.toNanos(45)) {
                    Thread.sleep(1000);
                    recoveredMeasured = sendMeasured(client, global);
                }
            }
            report.put("recoveryMs", (System.nanoTime() - recoveryStart) / 1e6);
            var recovered = recoveredMeasured.response();
            report.put("recoveredSql", recoveredMeasured.sql());
            assertThat(recovered.statusCode()).isEqualTo(200);
            assertMixedPage(json.readTree(recovered.body()), orderedIds, 0, words);
            assertThat(route("es_success") - esBefore).isEqualTo(1);
            report.put("recoveryVerified", true);
            report.put("sqlControls", measureSqlControls(client, fixture, global));
            assertThat(sqlProbe.pendingCount()).isZero();
            if (resources) {
                report.put("resourceSizing", resourceSizing(client));
            }
            if (sustained) {
                var plans = new LinkedHashMap<String, JsonNode>();
                plans.put("first", explain("common", 0));
                plans.put("deep", explain("common", 1900));
                report.put("poolWorkMemAfter", pooledWorkMem(pool, defaultWorkMem));
                report.put("fallbackPlans", summarizePlans(words, plans));
                if (cardinality) {
                    report.put("pairedGuardParityCases", verifyScopedGuardParity());
                    var pairedPlans = new LinkedHashMap<String, JsonNode>();
                    for (boolean guard : List.of(false, true)) {
                        String name = guard ? "exists" : "equality";
                        pairedPlans.put(name + "-first", explain("common", 0, guard));
                        pairedPlans.put(name + "-deep", explain("common", 1900, guard));
                    }
                    report.put("pairedGuardPlans", summarizePlans(words, pairedPlans));
                    json.writerWithDefaultPrettyPrinter()
                            .writeValue(
                                    output.resolveSibling("paired-guard-plans.json").toFile(),
                                    pairedPlans);
                }
                json.writerWithDefaultPrettyPrinter()
                        .writeValue(output.resolveSibling("fallback-plans.json").toFile(), plans);
            }
            if (diverse) report.put("rightsEvidence", verifyRestrictedRelease(client, global));
            report.put("accepted", true);
        } finally {
            if (sustained && !fault.equals("missing")) setFault("healthy");
            json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), report);
            var summary = new LinkedHashMap<>(report);
            summary.remove("requestSqlSamples");
            System.out.println("R4_MIXED " + json.writeValueAsString(summary));
        }
    }

    private record SearchCase(String keyword, int page, String segment) {}

    private static SearchCase searchCase(boolean diverse, int wave, int slot) {
        if (slot >= 16) return new SearchCase("common", 0, "protected");
        if (!diverse) return new SearchCase("common", wave * 16 + slot + 1, "sequential");
        if (slot < 6) return new SearchCase("common", wave * 6 + slot + 1, "sequential");
        if (slot < 10) {
            int page = 1 + Math.floorMod(wave * 137 + slot * 257, 2400);
            return new SearchCase("common", page, "random");
        }
        if (slot < 13) {
            return new SearchCase("common sample " + (wave * 3 + slot + 2), 0, "selective");
        }
        if (slot < 15) return new SearchCase("absent-r4-" + (wave * 2 + slot), 0, "missing");
        return new SearchCase(wave % 2 == 0 ? "一" : "a", 0, "language");
    }

    private static String searchPath(String keyword, int page) {
        return "/api/v1/search?keyword="
                + java.net.URLEncoder.encode(keyword, java.nio.charset.StandardCharsets.UTF_8)
                + "&size=20&page="
                + page;
    }

    private static Map<String, Object> mixedSegments(List<MixedSample> samples) {
        var result = new LinkedHashMap<String, Object>();
        for (String segment : List.of("sequential", "random", "selective", "missing", "language")) {
            var rows = samples.stream().filter(x -> x.segment().equals(segment)).toList();
            result.put(
                    segment,
                    Map.of(
                            "attempted",
                            rows.size(),
                            "ok",
                            rows.stream().filter(x -> x.status() == 200).count(),
                            "busy",
                            rows.stream().filter(x -> x.status() == 503).count(),
                            "p95AllMs",
                            percentile(
                                    rows.stream().map(MixedSample::nanos).sorted().toList(), .95)));
        }
        return result;
    }

    private static double pageCacheCount(String outcome) {
        return io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.page_cache", "outcome", outcome)
                .count();
    }

    private Map<String, Object> verifyPollution(HttpClient client, boolean adaptive)
            throws Exception {
        String target = searchPath("needleunique", 0);
        var initial = sendMeasured(client, target).response();
        assertThat(initial.statusCode()).isEqualTo(200);
        assertThat(json.readTree(initial.body()).path("totalElements").asLong()).isEqualTo(1);
        double evictions = pageCacheCount("evicted");
        double emptyEvictions = pageCacheCount("empty_evicted");
        for (int i = 0; i < 80; i++) {
            var response = sendMeasured(client, searchPath("pollution-r4-" + i, 0)).response();
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(json.readTree(response.body()).path("totalElements").asLong()).isZero();
        }
        double delta = pageCacheCount("evicted") - evictions;
        assertThat(delta).isGreaterThanOrEqualTo(17);
        long calls = rankingCalls();
        var replay = sendMeasured(client, target).response();
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(json.readTree(replay.body())).isEqualTo(json.readTree(initial.body()));
        long reload = rankingCalls() - calls;
        assertThat(reload).isEqualTo(adaptive ? 0 : 1);
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("distinctKeys", 80);
        evidence.put("evictions", delta);
        evidence.put("targetReloads", reload);
        if (adaptive) {
            assertThat(pageCacheCount("empty_evicted") - emptyEvictions).isEqualTo(delta);
            evidence.put("emptyEvictions", delta);
            // Positive entries must still be evictable. These five-digit terms each match one word.
            for (int i = 0; i < 80; i++) {
                var response =
                        sendMeasured(client, searchPath("common sample " + (40000 + i), 0))
                                .response();
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(json.readTree(response.body()).path("totalElements").asLong())
                        .isEqualTo(1);
            }
            long positiveCalls = rankingCalls();
            var after = sendMeasured(client, target).response();
            assertThat(after.statusCode()).isEqualTo(200);
            assertThat(json.readTree(after.body())).isEqualTo(json.readTree(initial.body()));
            long positiveReload = rankingCalls() - positiveCalls;
            assertThat(positiveReload).isEqualTo(1);
            evidence.put("positiveKeys", 80);
            evidence.put("positiveTargetReloads", positiveReload);
        }
        return evidence;
    }

    private Map<String, Object> verifyRestrictedRelease(HttpClient client, String global)
            throws Exception {
        // Warm the SQL cache again after recovery diagnostics; force reader failure.
        setFault("transport");
        String scoped = global + "&releaseId=" + release;
        var warm = sendMeasured(client, scoped).response();
        assertThat(warm.statusCode()).isEqualTo(200);
        assertThat(json.readTree(warm.body()).path("items").size()).isPositive();
        double hits = pageCacheCount("hit");
        var cached = sendMeasured(client, scoped).response();
        assertThat(cached.statusCode()).isEqualTo(200);
        assertThat(json.readTree(cached.body())).isEqualTo(json.readTree(warm.body()));
        assertThat(pageCacheCount("hit") - hits).isEqualTo(1);
        jdbc.update(
                """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,evidence_reference,reason,actor_id)
VALUES (?,?,?,'RESTRICTED','synthetic benchmark only','test revoke',?)
""",
                UUID.randomUUID(),
                release,
                digest,
                actor);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM visible_catalog_levels", Long.class))
                .isZero();
        // All readers start after the committed distribution decision.
        try (var executor = Executors.newFixedThreadPool(4)) {
            var futures = new ArrayList<java.util.concurrent.Future<HttpResponse<byte[]>>>();
            for (int i = 0; i < 4; i++) {
                String path = i < 2 ? scoped : global;
                futures.add(executor.submit(() -> sendMeasured(client, path).response()));
            }
            for (int i = 0; i < 4; i++) {
                var response = futures.get(i).get(15, TimeUnit.SECONDS);
                if (i < 2) {
                    assertThat(response.statusCode()).isEqualTo(404);
                } else {
                    assertThat(response.statusCode()).isEqualTo(200);
                    var body = json.readTree(response.body());
                    assertThat(body.path("totalElements").asLong()).isZero();
                    assertThat(body.path("items").size()).isZero();
                }
            }
        }
        setFault("healthy");
        return Map.of("scoped404", 2, "globalEmpty", 2, "visibleReleases", 0, "warmCacheHits", 1);
    }

    private int verifyWindowBoundaries(HttpClient client, String global) throws Exception {
        var baseline = new JdbcDictionaryRepository(jdbc, json, false);
        int checked = 0;
        for (int page : List.of(0, 1, 4, 5, 2498, 2499, 2500, 2504)) {
            var expected =
                    baseline.search(
                            new CatalogSearch("common", null, null, page, 20, release), "ALL");
            var response = sendMeasured(client, global + "&page=" + page).response();
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(json.readTree(response.body()))
                    .isEqualTo(json.readTree(json.writeValueAsString(expected)));
            checked++;
        }
        var expected =
                baseline.search(new CatalogSearch("common", null, null, 499, 100, release), "ALL");
        var response =
                sendMeasured(client, global.replace("size=20", "size=100") + "&page=499")
                        .response();
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()))
                .isEqualTo(json.readTree(json.writeValueAsString(expected)));
        return checked + 1;
    }

    private long rankingCalls() {
        return jdbc.queryForObject(
                """
SELECT coalesce(sum(calls),0)::bigint FROM pg_stat_statements
WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
AND query ~* '^with needles'
""",
                Long.class);
    }

    private static Map<String, Double> flightCounts() {
        var counts = new LinkedHashMap<String, Double>();
        for (String outcome :
                List.of("leader", "follower", "released", "timeout", "bypass", "interrupted")) {
            counts.put(
                    outcome,
                    io.micrometer.core.instrument.Metrics.counter(
                                    "laoban.dictionary.sql.single_flight", "outcome", outcome)
                            .count());
        }
        return counts;
    }

    private static double windowCount(String outcome) {
        return io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.page_window", "outcome", outcome)
                .count();
    }

    private void configureCardinalityStats() {
        // Disposable benchmark database only; do not change production schema/statistics.
        for (String column : List.of("grams", "key_value", "channel", "release_id")) {
            jdbc.execute(
                    "ALTER TABLE dictionary_search_keys ALTER COLUMN "
                            + column
                            + " SET STATISTICS 1000");
        }
        jdbc.execute(
                """
CREATE STATISTICS r4_key_scope_stats (mcv, dependencies)
ON release_id, normalizer_version, channel, entity_type FROM dictionary_search_keys
""");
        jdbc.execute("ALTER STATISTICS r4_key_scope_stats SET STATISTICS 1000");
    }

    private Map<String, Object> cardinalityStats() {
        var columns =
                jdbc.queryForList(
                        """
SELECT attname AS column_name, attstattarget AS target
FROM pg_attribute WHERE attrelid='dictionary_search_keys'::regclass
AND attname IN ('grams','key_value','channel','release_id') ORDER BY attname
""");
        var extended =
                jdbc.queryForList(
                        """
SELECT statistics_name, kinds::text AS kinds FROM pg_stats_ext
WHERE tablename='dictionary_search_keys' AND statistics_name='r4_key_scope_stats'
""");
        return Map.of("columns", columns, "extended", extended);
    }

    private long scopedGuardCalls() {
        return jdbc.queryForObject(
                """
SELECT coalesce(sum(calls),0)::bigint FROM pg_stat_statements
WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
AND query ~* '^with needles' AND query ~* 'EXISTS[(]SELECT [^ ]+ FROM scoped_projection[)]'
""",
                Long.class);
    }

    private int verifyScopedGuardParity() {
        var baseline = new JdbcDictionaryRepository(jdbc, json, false);
        var candidate = new JdbcDictionaryRepository(jdbc, json, true);
        int checked = 0;
        for (String term : List.of("common", "a", "书", "nonexistent-r4", "%_")) {
            for (String type : List.of("ALL", "WORD", "CHARACTER")) {
                for (int page : List.of(0, 1900, 2500)) {
                    var query = new CatalogSearch(term, null, null, page, 20, release);
                    assertThat(candidate.search(query, type))
                            .isEqualTo(baseline.search(query, type));
                    checked++;
                }
            }
        }
        return checked;
    }

    private static double workMemApplied() {
        return io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.work_mem_applied")
                .count();
    }

    private static String pooledWorkMem(HikariDataSource pool, String expected) throws Exception {
        var connections = new ArrayList<java.sql.Connection>();
        try {
            for (int i = 0; i < pool.getMaximumPoolSize(); i++) {
                connections.add(pool.getConnection());
            }
            String baseline = expected;
            for (var connection : connections) {
                try (var statement = connection.createStatement();
                        var result = statement.executeQuery("SHOW work_mem")) {
                    assertThat(result.next()).isTrue();
                    if (baseline == null) baseline = result.getString(1);
                    assertThat(result.getString(1)).isEqualTo(baseline);
                }
            }
            return java.util.Objects.requireNonNull(baseline);
        } finally {
            for (var connection : connections) connection.close();
        }
    }

    private static void setFault(String fault) throws Exception {
        Path path = Path.of(System.getProperty("r4.faultFile"));
        Path next = path.resolveSibling(path.getFileName() + ".next");
        Files.writeString(next, fault);
        Files.move(
                next,
                path,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private List<Map<String, Object>> sqlHotspots() {
        return jdbc.queryForList(
                """
SELECT queryid::text AS query_id,calls,total_exec_time AS total_ms,
       mean_exec_time AS mean_ms,shared_blks_hit,shared_blks_read,temp_blks_written,
       CASE WHEN query ~* '^with needles' THEN 'RANKING' ELSE 'OTHER_SELECT' END AS category
FROM pg_stat_statements
WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
  AND query ~* '^(select|with)' AND query NOT ILIKE '%pg_stat_statements%'
ORDER BY total_exec_time DESC LIMIT 10
""");
    }

    private Map<String, Object> resourceSizing(HttpClient client) throws Exception {
        var result = new LinkedHashMap<String, Object>();
        result.put("dbMemoryLimit", dbFile("/sys/fs/cgroup/memory.max"));
        result.put("dbMemoryPeak", numericFile("/sys/fs/cgroup/memory.peak"));
        result.put("dbMemoryEvents", dbFile("/sys/fs/cgroup/memory.events"));
        result.put("dbCpuQuota", dbFile("/sys/fs/cgroup/cpu.max"));
        result.put("dbCpuStat", dbFile("/sys/fs/cgroup/cpu.stat"));
        result.put("jvmMaxHeapBytes", Runtime.getRuntime().maxMemory());
        result.put("jvmAvailableProcessors", Runtime.getRuntime().availableProcessors());
        result.put(
                "dbSizeBytes",
                jdbc.queryForObject("SELECT pg_database_size(current_database())", Long.class));
        result.put("dbMaxConnections", jdbc.queryForObject("SHOW max_connections", Integer.class));
        result.put("dbSharedBuffers", jdbc.queryForObject("SHOW shared_buffers", String.class));
        String activeIndex =
                jdbc.queryForObject(
                        "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?"
                                + " AND state='READY'",
                        String.class,
                        release);
        var stats = esRequest(client, "GET", "/" + activeIndex + "/_stats/store");
        result.put(
                "esPrimaryStoreBytes",
                stats.path("_all").path("primaries").path("store").path("size_in_bytes").asLong());
        return result;
    }

    private void assertMixedPage(JsonNode result, List<UUID> ids, int page, int words) {
        assertThat(result.path("totalElements").asLong()).isEqualTo(words - 1L);
        assertThat(result.path("page").asInt()).isEqualTo(page);
        assertThat(result.path("items").size()).isEqualTo(20);
        for (int i = 0; i < 20; i++) {
            var item = result.path("items").get(i);
            assertThat(item.path("id").asText()).isEqualTo(ids.get(page * 20 + i).toString());
            assertThat(item.path("releaseId").asText()).isEqualTo(release.toString());
            assertThat(item.path("revisionNo").asInt()).isEqualTo(1);
            assertThat(item.path("matchType").asText()).isEqualTo("VI_PREFIX");
        }
    }

    private static double coldAdmissionCount(String outcome) {
        return io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.cold_admission", "outcome", outcome)
                .count();
    }

    // R5 is a separate opt-in workload. Existing R07/R4 selectors are unchanged.
    private void measureMvp(HikariDataSource pool, Fixture fixture) throws Exception {
        assertThat(Boolean.getBoolean("r0716.paired")).isTrue();
        assertThat(Boolean.getBoolean("r4.mixed")).isFalse();
        assertThat(Boolean.getBoolean("r4.resources")).isTrue();
        assertThat(Boolean.getBoolean("r4.fairAdmission")).isFalse();
        assertThat(Boolean.getBoolean("r4.adaptiveCache")).isFalse();
        assertThat(Boolean.getBoolean("r4.existsGuard")).isFalse();
        assertThat(Integer.getInteger("r4.workMemMiB", 0)).isZero();
        assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
        assertThat(sqlProbe).isNotNull();
        String scenario = System.getProperty("r5.scenario", "healthy");
        assertThat(scenario).isIn("healthy", "missing", "transport", "slow", "recovery");
        String policy = System.getProperty("r5.policy", "control");
        assertThat(policy).isIn("control", "candidate");
        boolean candidate = policy.equals("candidate");
        assertThat(Integer.getInteger("r4.coldLimit", 0)).isEqualTo(candidate ? 2 : 0);
        assertThat(Integer.getInteger("r4.waitMs", 0)).isEqualTo(candidate ? 500 : 0);
        assertThat(Integer.getInteger("r4.maxWaiters", 0)).isEqualTo(candidate ? 16 : 0);
        assertThat(Boolean.getBoolean("r4.earlyAdmission")).isEqualTo(candidate);
        assertThat(Boolean.getBoolean("r4.pageWindow")).isEqualTo(candidate);
        assertThat(Boolean.getBoolean("r4.singleFlight")).isEqualTo(candidate);
        int clients = Integer.getInteger("r5.clients", 5);
        int round = Integer.getInteger("r5.round", 1);
        boolean smoke = Boolean.getBoolean("r5.smoke");
        int waves = smoke ? 20 : MvpBenchmarkPlan.fullWaves(clients);
        var schedule = MvpBenchmarkPlan.schedule(clients, waves, round);
        String sha = System.getenv().getOrDefault("R07_SOURCE_SHA", "");
        assertThat(sha).matches("[0-9a-f]{40}");
        Path modeFile = Path.of(System.getProperty("r4.faultFile"));
        assertThat(Files.readString(modeFile).strip()).isEqualTo("healthy");
        var report = new LinkedHashMap<String, Object>();
        report.put("sha", sha);
        report.put("scope", "synthetic sealed R07 fixture; NOT real HSK1 acceptance");
        report.put("mode", smoke ? "SMOKE" : "FULL_CELL");
        report.put("scenario", scenario);
        report.put("policy", policy);
        report.put("clients", clients);
        report.put("round", round);
        report.put("waves", waves);
        report.put("datasetWords", 504);
        report.put("datasetCharacters", 300);
        report.put("links", fixture.links());
        report.put("releaseId", release);
        report.put("poolSize", pool.getMaximumPoolSize());
        report.put("schedule", schedule);
        report.put(
                "coldDefinition", "cold-intent; unique raw request keys, not proven cache misses");
        report.put(
                "pacing",
                "one synchronous wave per second; late starts recorded, no dropped attempts");
        report.put("completed", false);
        report.put("fullAcceptance", false);
        Path output = Path.of("target", "r505", "cell.json");
        Files.createDirectories(output.getParent());
        Files.createFile(output);
        var samples = new ArrayList<MvpBenchmarkPlan.Sample>();
        var lateness = new ArrayList<Double>();
        report.put("samples", samples);
        report.put("waveLatenessMs", lateness);
        var client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .version(HttpClient.Version.HTTP_1_1)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        try {
            var cluster = esRequest(client, "GET", "/");
            assertThat(cluster.path("cluster_name").asText()).isEqualTo("laoban-r0710-spike");
            assertThat(cluster.path("version").path("number").asText()).isEqualTo("8.19.26");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM visible_catalog_levels", Long.class))
                    .isEqualTo(1L);
            assertThat(fixture.word()).isEqualTo(MvpBenchmarkPlan.seedId("word", 1));
            assertThat(fixture.character()).isEqualTo(MvpBenchmarkPlan.seedId("char", 1));
            var active = json.readTree(send(client, "/api/v1/levels/" + level + "/release").body());
            assertThat(active.path("id").asText()).isEqualTo(release.toString());
            assertThat(active.path("counts").path("words").asInt()).isEqualTo(504);
            assertThat(active.path("counts").path("characters").asInt()).isEqualTo(300);
            assertThat(active.path("counts").path("links").asInt()).isEqualTo(828);

            // Oracle uses seed facts + the Java ranking reference, not SQL projection or ES output.
            var entities = MvpBenchmarkPlan.seedEntities();
            var rankings = new java.util.HashMap<String, List<MvpBenchmarkPlan.Hit>>();
            for (var wave : schedule) {
                for (var q : wave) {
                    if (!q.group().equals("detail")) {
                        rankings.computeIfAbsent(
                                q.keyword(), k -> MvpBenchmarkPlan.rank(k, entities));
                    }
                }
            }
            assertThat(rankings.get("common")).hasSize(503);
            var warm = new MvpBenchmarkPlan.Query("warm", "common", 0, 20, "");
            var detailBodies = new java.util.HashMap<String, JsonNode>();
            for (String type : List.of("word", "character")) {
                var q = new MvpBenchmarkPlan.Query("detail", "", 0, 0, type);
                var response = send(client, q.path(release, fixture.word(), fixture.character()));
                assertThat(response.statusCode()).isEqualTo(200);
                var body = json.readTree(response.body());
                assertThat(body.path("releaseId").asText()).isEqualTo(release.toString());
                assertThat(body.path("revisionNo").asInt()).isEqualTo(1);
                assertThat(body.path("hanzi").asText()).isEqualTo(MvpBenchmarkPlan.han(1));
                if (type.equals("word")) {
                    assertThat(body.path("id").asText()).isEqualTo(fixture.word().toString());
                    assertThat(body.path("pinyin").asText()).isEqualTo("ā");
                    assertThat(body.path("meaningVi").asText()).isEqualTo("needleunique");
                    assertThat(body.path("characters").size()).isEqualTo(1);
                    assertThat(body.path("characters").get(0).path("characterId").asText())
                            .isEqualTo(fixture.character().toString());
                } else {
                    assertThat(body.path("id").asText()).isEqualTo(fixture.character().toString());
                    assertThat(body.path("readings").get(0).path("pinyin").asText()).isEqualTo("ā");
                    assertThat(body.path("meaningVi").asText()).isEqualTo("synthetic character");
                }
                detailBodies.put(type, body);
            }
            for (int i = 0; i < 10; i++) {
                assertMvpSearch(client, fixture, warm, rankings.get("common"));
            }
            var worker =
                    new com.laoban.catalog.infrastructure.search.DictionaryIndexWorker(
                            new com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox(
                                    jdbc, json),
                            json,
                            "http://127.0.0.1:19210",
                            "");
            worker.poll();
            String index = mvpReadyIndex();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT document_count FROM dictionary_index_outbox WHERE"
                                            + " release_id=?",
                                    Long.class,
                                    release))
                    .isEqualTo(804L);
            long esBefore = route("es_success");
            assertMvpSearch(client, fixture, warm, rankings.get("common"));
            assertThat(route("es_success") - esBefore).isEqualTo(1L);

            if (scenario.equals("missing") || scenario.equals("recovery")) {
                esRequest(client, "DELETE", "/" + index);
                if (scenario.equals("recovery")) {
                    assertMvpSearch(client, fixture, warm, rankings.get("common"));
                    assertMvpPending();
                    worker.poll();
                    assertThat(mvpReadyIndex()).isNotEqualTo(index);
                    report.put(
                            "preMeasurementRecoveryMs",
                            awaitMvpRecovery(client, fixture, warm, rankings.get("common")));
                }
            } else if (scenario.equals("transport") || scenario.equals("slow")) {
                setFault(scenario);
            }

            boolean fault = List.of("missing", "transport", "slow").contains(scenario);
            awaitFullPool(pool);
            awaitIdle(pool);
            resetStats();
            var poolBefore = poolSnapshot(pool);
            long routeBefore = route("es_success");
            long remoteBefore = route("remote_or_integrity_failure");
            long missingBefore = route("missing_index");
            long notReadyBefore = route("not_ready");
            long circuitBefore = route("circuit_or_busy");
            double cacheBefore = sqlCacheCount("hit");
            long cpuBefore = processCpu();
            long started = System.nanoTime();
            long previousEsSuccess = routeBefore;
            long previousRemoteFailure = remoteBefore;
            var anomalousWaves = new ArrayList<Map<String, Object>>();
            report.put("anomalousWaves", anomalousWaves);
            try (var executor = Executors.newFixedThreadPool(clients)) {
                for (int wave = 0; wave < schedule.size(); wave++) {
                    long due = started + TimeUnit.SECONDS.toNanos(wave);
                    long remaining = due - System.nanoTime();
                    if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
                    lateness.add(Math.max(0L, System.nanoTime() - due) / 1e6);
                    var ready = new CountDownLatch(clients);
                    var go = new CountDownLatch(1);
                    var tasks =
                            new ArrayList<java.util.concurrent.Future<MvpBenchmarkPlan.Sample>>();
                    final int waveNumber = wave;
                    for (int slot = 0; slot < clients; slot++) {
                        final int position = slot;
                        var q = schedule.get(wave).get(slot);
                        tasks.add(
                                executor.submit(
                                        () -> {
                                            ready.countDown();
                                            go.await();
                                            return mvpSample(
                                                    client,
                                                    fixture,
                                                    q,
                                                    rankings,
                                                    detailBodies,
                                                    waveNumber,
                                                    position);
                                        }));
                    }
                    try {
                        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                    } finally {
                        go.countDown();
                    }
                    for (var task : tasks) samples.add(task.get(20, TimeUnit.SECONDS));
                    if (!fault) {
                        long currentEsSuccess = route("es_success");
                        long currentRemoteFailure = route("remote_or_integrity_failure");
                        if (currentEsSuccess - previousEsSuccess != clients - 1
                                || currentRemoteFailure != previousRemoteFailure) {
                            var anomaly =
                                    Map.<String, Object>of(
                                            "wave", wave,
                                            "esSuccesses", currentEsSuccess - previousEsSuccess,
                                            "remoteFailures",
                                                    currentRemoteFailure - previousRemoteFailure);
                            anomalousWaves.add(anomaly);
                        }
                        previousEsSuccess = currentEsSuccess;
                        previousRemoteFailure = currentRemoteFailure;
                    }
                }
                long remaining = started + TimeUnit.SECONDS.toNanos(waves) - System.nanoTime();
                if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
            }
            double elapsed = (System.nanoTime() - started) / 1e9;
            awaitIdle(pool);
            report.put("elapsedSeconds", elapsed);
            report.put("offeredRequests", (long) waves * clients);
            report.put("completedRequests", samples.size());
            report.put("throughput", samples.size() / elapsed);
            report.put("connectionTimeouts", poolSnapshot(pool).timeouts() - poolBefore.timeouts());
            report.put("sqlSelectCalls", selectCalls());
            report.put("sqlExecutionMs", sqlExecutionMs());
            report.put("processCpuSeconds", (processCpu() - cpuBefore) / 1e9);
            report.put("jvmMaxHeapBytes", Runtime.getRuntime().maxMemory());
            report.put(
                    "jvmHeapUsedAfterBytes",
                    ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
            report.put("dbMemoryLimit", numericFile("/sys/fs/cgroup/memory.max"));
            report.put("dbMemoryPeakBytes", numericFile("/sys/fs/cgroup/memory.peak"));
            report.put("dbMemoryEvents", dbFile("/sys/fs/cgroup/memory.events"));
            long esSuccess = route("es_success") - routeBefore;
            long remoteFailures = route("remote_or_integrity_failure") - remoteBefore;
            long missingIndexes = route("missing_index") - missingBefore;
            long notReady = route("not_ready") - notReadyBefore;
            long circuit = route("circuit_or_busy") - circuitBefore;
            report.put("esSuccesses", esSuccess);
            report.put("remoteFailures", remoteFailures);
            report.put("missingIndexes", missingIndexes);
            report.put("notReady", notReady);
            report.put("circuitOrBusy", circuit);
            report.put("sqlPageCacheHits", sqlCacheCount("hit") - cacheBefore);
            var grouped = new LinkedHashMap<String, Map<String, Object>>();
            for (String group : MvpBenchmarkPlan.GROUPS) {
                grouped.put(
                        group,
                        MvpBenchmarkPlan.metrics(
                                samples.stream().filter(x -> x.group().equals(group)).toList(),
                                group,
                                fault));
            }
            grouped.put(
                    "cold",
                    MvpBenchmarkPlan.metrics(
                            samples.stream()
                                    .filter(x -> MvpBenchmarkPlan.COLD.contains(x.group()))
                                    .toList(),
                            "cold",
                            fault));
            report.put("groups", grouped);
            long successfulSearches =
                    samples.stream()
                            .filter(
                                    x ->
                                            !x.group().equals("detail")
                                                    && x.status() == 200
                                                    && x.failure() == null)
                            .count();
            boolean routeVerified =
                    MvpBenchmarkPlan.routeVerified(
                            scenario,
                            esSuccess,
                            remoteFailures,
                            missingIndexes,
                            notReady,
                            successfulSearches);
            report.put("routeVerified", routeVerified);
            System.out.println(
                    "R505_ROUTE "
                            + json.writeValueAsString(
                                    Map.of(
                                            "scenario", scenario,
                                            "policy", policy,
                                            "esSuccesses", esSuccess,
                                            "remoteFailures", remoteFailures,
                                            "missingIndexes", missingIndexes,
                                            "notReady", notReady,
                                            "circuitOrBusy", circuit,
                                            "verified", routeVerified)));
            assertThat(samples).hasSize(waves * clients);
            assertThat(sqlProbe.pendingCount()).isZero();
            if (scenario.equals("missing")) {
                assertMvpPending();
                worker.poll();
                assertThat(mvpReadyIndex()).isNotEqualTo(index);
            } else if (fault) {
                setFault("healthy");
            }
            if (fault) {
                report.put(
                        "recoveryProbeMs",
                        awaitMvpRecovery(client, fixture, warm, rankings.get("common")));
            }
            report.put("recoveryVerified", fault || scenario.equals("recovery"));
            boolean noUnexpected = samples.stream().noneMatch(x -> x.failure() != null);
            boolean requiredAvailable =
                    samples.stream()
                            .filter(x -> !fault || !MvpBenchmarkPlan.COLD.contains(x.group()))
                            .allMatch(x -> x.status() == 200 && x.failure() == null);
            report.put("correctnessPassed", noUnexpected);
            report.put("requiredAvailabilityPassed", requiredAvailable);
            report.put(
                    "cellLatencyAvailabilityPassed",
                    !smoke
                            && routeVerified
                            && elapsed >= 120
                            && grouped.values().stream()
                                    .allMatch(m -> Boolean.TRUE.equals(m.get("passed")))
                            && poolSnapshot(pool).timeouts() - poolBefore.timeouts() == 0);
            report.put("completed", true);
            // Threshold failures are retained as evidence, not mistaken for missing/broken harness.
            // Any corrupt response, timeout or unexpected status is a test failure even in smoke.
            assertThat(noUnexpected).isTrue();
            if (smoke) assertThat(requiredAvailable).isTrue();
            System.out.println(
                    "R505_CELL "
                            + json.writeValueAsString(
                                    Map.of(
                                            "scenario", scenario,
                                            "policy", policy,
                                            "mode", report.get("mode"),
                                            "completedRequests", samples.size(),
                                            "correctnessPassed", noUnexpected,
                                            "requiredAvailabilityPassed", requiredAvailable,
                                            "cellLatencyAvailabilityPassed",
                                                    report.get("cellLatencyAvailabilityPassed"))));
            System.out.println("R505_GROUPS " + json.writeValueAsString(grouped));
            System.out.println("R505_ANOMALIES " + json.writeValueAsString(anomalousWaves));
            assertThat(routeVerified).isTrue();
        } finally {
            json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), report);
            setFault("healthy");
        }
    }

    private String mvpReadyIndex() {
        String index =
                jdbc.queryForObject(
                        "SELECT index_name FROM dictionary_index_outbox WHERE release_id=? AND"
                                + " state='READY'",
                        String.class,
                        release);
        assertThat(index).matches("laoban-dict-v1-" + release + "-[0-9a-f-]{36}");
        return index;
    }

    private void assertMvpPending() {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                String.class,
                                release))
                .isEqualTo("PENDING");
    }

    private long awaitMvpRecovery(
            HttpClient client,
            Fixture fixture,
            MvpBenchmarkPlan.Query q,
            List<MvpBenchmarkPlan.Hit> expected)
            throws Exception {
        long start = System.nanoTime();
        long deadline = start + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            long before = route("es_success");
            assertMvpSearch(client, fixture, q, expected);
            if (route("es_success") > before) return (System.nanoTime() - start) / 1_000_000;
            Thread.sleep(500);
        }
        throw new IllegalStateException("No proven ES recovery within 45 seconds");
    }

    private void assertMvpSearch(
            HttpClient client,
            Fixture fixture,
            MvpBenchmarkPlan.Query q,
            List<MvpBenchmarkPlan.Hit> expected)
            throws Exception {
        var response = send(client, q.path(release, fixture.word(), fixture.character()));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(mvpMatches(json.readTree(response.body()), q, expected)).isTrue();
    }

    private boolean mvpMatches(
            JsonNode body, MvpBenchmarkPlan.Query q, List<MvpBenchmarkPlan.Hit> hits) {
        var page = MvpBenchmarkPlan.page(hits, q);
        if (body.path("totalElements").asLong(-1) != hits.size()
                || body.path("totalPages").asLong(-1) != (hits.size() + q.size() - 1) / q.size()
                || body.path("page").asInt(-1) != q.page()
                || body.path("size").asInt(-1) != q.size()
                || !body.path("items").isArray()
                || body.path("items").size() != page.size()) return false;
        for (int i = 0; i < page.size(); i++) {
            var expected = page.get(i);
            var e = expected.entity();
            var actual = body.path("items").get(i);
            if (!actual.path("id").asText().equals(e.id().toString())
                    || !actual.path("type").asText().equals(e.type())
                    || !actual.path("releaseId").asText().equals(release.toString())
                    || !actual.path("levelId").asText().equals(level.toString())
                    || !actual.path("releaseVersion").asText().equals("benchmark-1")
                    || actual.path("revisionNo").asInt(-1) != 1
                    || !actual.path("hanzi").asText().equals(e.hanzi())
                    || !actual.path("traditional").isNull()
                            && !actual.path("traditional").isMissingNode()
                    || !actual.path("meaningVi").asText().equals(e.meaning())
                    || !actual.path("pinyin").isArray()
                    || actual.path("pinyin").size() != 1
                    || !actual.path("pinyin").get(0).asText().equals(e.pinyin())
                    || !actual.path("matchType").asText().equals(expected.match().type()))
                return false;
        }
        return true;
    }

    private MvpBenchmarkPlan.Sample mvpSample(
            HttpClient client,
            Fixture fixture,
            MvpBenchmarkPlan.Query q,
            Map<String, List<MvpBenchmarkPlan.Hit>> rankings,
            Map<String, JsonNode> details,
            int wave,
            int slot)
            throws InterruptedException {
        long start = System.nanoTime();
        long nanos;
        int status = 0;
        long executions = -1, selects = -1;
        String failure = null;
        try {
            var measured =
                    sendMeasured(client, q.path(release, fixture.word(), fixture.character()));
            nanos = System.nanoTime() - start;
            var response = measured.response();
            status = response.statusCode();
            executions = measured.sql().executions();
            selects = measured.sql().selectCalls();
            if (status == 200) {
                var body = json.readTree(response.body());
                boolean match =
                        q.group().equals("detail")
                                ? body.equals(details.get(q.detail()))
                                : mvpMatches(body, q, rankings.get(q.keyword()));
                if (!match) failure = "PARITY_MISMATCH";
            } else if (status != 503
                    || !json.readTree(response.body())
                            .path("code")
                            .asText()
                            .equals("RELEASE_UNAVAILABLE")) {
                failure = "UNEXPECTED_STATUS_OR_PROBLEM";
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        } catch (Exception e) {
            nanos = System.nanoTime() - start;
            failure = e.getClass().getSimpleName();
        }
        return new MvpBenchmarkPlan.Sample(
                wave, slot, q.group(), status, nanos, failure, executions, selects);
    }

    private void measurePaired(
            int words, int chars, int warm, int seconds, HikariDataSource pool, Fixture fixture)
            throws Exception {
        var client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .version(HttpClient.Version.HTTP_1_1)
                        .build();
        var cluster = esRequest(client, "GET", "/");
        assertThat(cluster.path("cluster_name").asText()).isEqualTo("laoban-r0710-spike");
        assertThat(cluster.path("version").path("number").asText()).isEqualTo("8.19.26");
        String scope = "releaseId=" + release + "&size=20";
        String broad = "/api/v1/search?keyword=common&" + scope;
        String single = "/api/v1/search?keyword=a&" + scope;
        var paired =
                List.of(
                        new Scenario(
                                "searchSelective",
                                "/api/v1/search?keyword=needleunique&" + scope,
                                5,
                                200),
                        new Scenario("searchBroad", broad, 5, 200),
                        new Scenario("searchSingleLetter", single, 5, 200),
                        new Scenario(
                                "searchMissing",
                                "/api/v1/search?keyword=absenttokenxyz&" + scope,
                                5,
                                200),
                        new Scenario(
                                "searchDeep", broad + "&page=" + Math.min(499, words / 40), 5, 200),
                        new Scenario(
                                "globalSearch", "/api/v1/search?keyword=common&size=20", 5, 200),
                        new Scenario(
                                "wordsBroad", "/api/v1/words?keyword=common&" + scope, 5, 200));
        var controls =
                new ArrayList<Scenario>(
                        List.of(
                                new Scenario("browse", "/api/v1/words?" + scope, 5, 0),
                                new Scenario(
                                        "wordDetail",
                                        "/api/v1/words/" + fixture.word() + "?releaseId=" + release,
                                        8,
                                        150),
                                new Scenario(
                                        "characterDetail",
                                        "/api/v1/characters/"
                                                + fixture.character()
                                                + "?releaseId="
                                                + release,
                                        8,
                                        150),
                                new Scenario(
                                        "reverse",
                                        "/api/v1/characters/"
                                                + fixture.character()
                                                + "/words?"
                                                + scope,
                                        5,
                                        0)));
        if (words >= 10000) controls.add(new Scenario("beyondWindow", broad + "&page=500", 5, 200));
        var report = new LinkedHashMap<String, Object>();
        report.put("sha", System.getenv().getOrDefault("R07_SOURCE_SHA", "local-record-sha"));
        report.put("datasetWords", words);
        report.put("datasetCharacters", chars);
        report.put("links", fixture.links());
        report.put("poolSize", pool.getMaximumPoolSize());
        report.put("warmupSeconds", warm);
        report.put("steadySeconds", seconds);
        report.put("mode", warm == 30 && seconds == 120 ? "FULL" : "SCREENING");
        report.put("esVersion", cluster.path("version").path("number").asText());
        report.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        report.put("maxJvmHeapBytes", Runtime.getRuntime().maxMemory());
        report.put("projectionBuildMs", fixture.projectionMillis());
        report.put("activationMs", fixture.activationMillis());
        report.put("projectionKeyCount", fixture.keyCount());
        report.put("dbMemoryLimit", dbFile("/sys/fs/cgroup/memory.max"));
        report.put("dbCpuQuota", dbFile("/sys/fs/cgroup/cpu.max"));
        report.put(
                "scope",
                "synthetic sealed fixture; same app and database, PostgreSQL then Elasticsearch");
        var rows = new ArrayList<Map<String, Object>>();
        report.put("measurements", rows);
        Path output = Path.of("target", "r0716", "paired-" + words + ".json");
        Files.createDirectories(output.getParent());
        assertThat(Files.exists(output)).isFalse();
        try {
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                    String.class,
                                    release))
                    .isEqualTo("PENDING");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM visible_catalog_levels", Long.class))
                    .isEqualTo(1L);
            var active = json.readTree(send(client, "/api/v1/levels/" + level + "/release").body());
            assertThat(active.path("id").asText()).isEqualTo(release.toString());
            assertThat(active.path("counts").path("words").asInt()).isEqualTo(words);
            assertThat(active.path("counts").path("characters").asInt()).isEqualTo(chars);
            assertBroadPageOracle(client, broad.replace("&size=20", ""), words);
            assertSingleLetterOracle(client, single.replace("&size=20", ""), words, chars);
            Map<String, byte[]> baseline = new LinkedHashMap<>();
            for (var scenario : paired) {
                var response = send(client, scenario.path());
                assertThat(response.statusCode()).isEqualTo(200);
                baseline.put(scenario.name(), response.body());
            }
            assertThat(
                            json.readTree(baseline.get("searchSelective"))
                                    .path("totalElements")
                                    .asLong())
                    .isEqualTo(1);
            assertThat(json.readTree(baseline.get("searchMissing")).path("totalElements").asLong())
                    .isZero();
            awaitFullPool(pool);
            for (var scenario : paired)
                for (int workers : List.of(1, 20)) {
                    rows.add(
                            pairedRow(
                                    client,
                                    scenario,
                                    workers,
                                    warm,
                                    seconds,
                                    pool,
                                    "PG",
                                    baseline.get(scenario.name())));
                }
            var worker =
                    new com.laoban.catalog.infrastructure.search.DictionaryIndexWorker(
                            new com.laoban.catalog.infrastructure.search.DictionaryIndexOutbox(
                                    jdbc, json),
                            json,
                            "http://127.0.0.1:19210",
                            "");
            long build = System.nanoTime();
            worker.poll();
            report.put("indexBuildMs", (System.nanoTime() - build) / 1e6);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                    String.class,
                                    release))
                    .isEqualTo("READY");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT document_count FROM dictionary_index_outbox WHERE"
                                            + " release_id=?",
                                    Long.class,
                                    release))
                    .isEqualTo((long) words + chars);
            String index =
                    jdbc.queryForObject(
                            "SELECT index_name FROM dictionary_index_outbox WHERE release_id=?",
                            String.class,
                            release);
            var stats = esRequest(client, "GET", "/" + index + "/_stats/store");
            report.put(
                    "indexBytes",
                    stats.path("_all")
                            .path("primaries")
                            .path("store")
                            .path("size_in_bytes")
                            .asLong(-1));
            assertThat((long) report.get("indexBytes")).isPositive();
            assertBroadPageOracle(client, broad.replace("&size=20", ""), words);
            assertSingleLetterOracle(client, single.replace("&size=20", ""), words, chars);
            for (var scenario : paired)
                for (int workers : List.of(1, 20)) {
                    assertThat(json.readTree(send(client, scenario.path()).body()))
                            .isEqualTo(json.readTree(baseline.get(scenario.name())));
                    rows.add(
                            pairedRow(
                                    client,
                                    scenario,
                                    workers,
                                    warm,
                                    seconds,
                                    pool,
                                    "ES",
                                    baseline.get(scenario.name())));
                }
            // Non-accelerated API paths remain in the same release acceptance evidence.
            for (var scenario : controls) {
                var expected = send(client, scenario.path());
                assertThat(expected.statusCode()).isEqualTo(200);
                rows.add(
                        pairedRow(
                                client,
                                scenario,
                                20,
                                warm,
                                seconds,
                                pool,
                                "CONTROL",
                                expected.body()));
            }
            // Fault injection is confined to the specific test generation and disposable cluster.
            assertThat(index).matches("laoban-dict-v1-" + release + "-[0-9a-f-]{36}");
            esRequest(client, "DELETE", "/" + index);
            var fallback = send(client, broad);
            assertThat(fallback.statusCode()).isEqualTo(200);
            assertThat(json.readTree(fallback.body()))
                    .isEqualTo(json.readTree(baseline.get("searchBroad")));
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT state FROM dictionary_index_outbox WHERE release_id=?",
                                    String.class,
                                    release))
                    .isEqualTo("PENDING");
            rows.add(
                    pairedRow(
                            client,
                            paired.get(1),
                            20,
                            warm,
                            seconds,
                            pool,
                            "OUTAGE",
                            baseline.get("searchBroad")));
            long rebuild = System.nanoTime();
            worker.poll();
            report.put("rebuildMs", (System.nanoTime() - rebuild) / 1e6);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT index_name FROM dictionary_index_outbox WHERE"
                                            + " release_id=? AND state='READY'",
                                    String.class,
                                    release))
                    .isNotEqualTo(index);
            long successes = route("es_success");
            var recovered = send(client, broad);
            assertThat(recovered.statusCode()).isEqualTo(200);
            assertThat(json.readTree(recovered.body()))
                    .isEqualTo(json.readTree(baseline.get("searchBroad")));
            assertThat(route("es_success") - successes).isEqualTo(1);
            report.put("recoveryVerified", true);
            report.put("oracleVerified", true);
            System.out.println(
                    "R0716_COMPLETE "
                            + words
                            + " "
                            + json.writeValueAsString(
                                    Map.of("rows", rows.size(), "recoveryVerified", true)));
        } finally {
            json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), report);
        }
    }

    private JsonNode esRequest(HttpClient client, String method, String path) throws Exception {
        var response =
                client.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:19210" + path))
                                .timeout(Duration.ofSeconds(30))
                                .method(method, HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private long route(String outcome) {
        return (long)
                io.micrometer.core.instrument.Metrics.counter(
                                "laoban.dictionary.search.route", "outcome", outcome)
                        .count();
    }

    private Map<String, Object> pairedRow(
            HttpClient client,
            Scenario scenario,
            int workers,
            int warm,
            int seconds,
            HikariDataSource pool,
            String engine,
            byte[] expected)
            throws Exception {
        if (warm > 0) {
            var warming = load(client, scenario.path(), workers, warm, expected);
            assertThat(warming).noneMatch(s -> "PARITY_MISMATCH".equals(s.failure()));
        }
        awaitIdle(pool);
        resetStats();
        var before = poolSnapshot(pool);
        var dbBefore = dbResources();
        long esBefore = route("es_success");
        double cacheHitsBefore = sqlCacheCount("hit");
        double cacheMissesBefore = sqlCacheCount("miss");
        long cpuBefore = processCpu(),
                heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        var points = new ArrayList<PoolPoint>();
        var sampler = Executors.newSingleThreadScheduledExecutor();
        long start = System.nanoTime();
        List<Sample> samples;
        double elapsed;
        try {
            sampler.scheduleAtFixedRate(
                    () -> points.add(poolPoint(pool)), 0, 50, TimeUnit.MILLISECONDS);
            samples = load(client, scenario.path(), workers, seconds, expected);
            elapsed = (System.nanoTime() - start) / 1e9;
        } finally {
            sampler.shutdownNow();
            assertThat(sampler.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        awaitIdle(pool);
        var after = poolSnapshot(pool);
        var dbAfter = dbResources();
        var row =
                summarize(
                        scenario,
                        workers,
                        elapsed,
                        samples,
                        selectCalls(),
                        processCpu() - cpuBefore,
                        heapBefore);
        row.put("engine", engine);
        row.put("poolSize", pool.getMaximumPoolSize());
        row.put("poolMetrics", poolMetrics(before, after, points));
        row.put("dbSqlExecutionMs", sqlExecutionMs());
        row.put(
                "dbCpuSeconds",
                dbBefore.cpuNanos() == null || dbAfter.cpuNanos() == null
                        ? null
                        : (dbAfter.cpuNanos() - dbBefore.cpuNanos()) / 1e9);
        row.put("dbMemoryAfterBytes", dbAfter.memoryBytes());
        row.put("esSuccesses", route("es_success") - esBefore);
        row.put("sqlPageCacheHits", sqlCacheCount("hit") - cacheHitsBefore);
        row.put("sqlPageCacheMisses", sqlCacheCount("miss") - cacheMissesBefore);
        row.put(
                "parityErrors",
                samples.stream().filter(s -> "PARITY_MISMATCH".equals(s.failure())).count());
        System.out.println(
                "R0716_RESULT "
                        + Integer.getInteger("r07.words", 0)
                        + " "
                        + json.writeValueAsString(row));
        return row;
    }

    private static double sqlCacheCount(String outcome) {
        return io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.page_cache", "outcome", outcome)
                .count();
    }

    private Fixture seed(int words, int chars) {
        return new TransactionTemplate(transactions)
                .execute(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO"
                                        + " identity_users(id,email,password_hash,role,status,email_verified_at)"
                                        + " VALUES (?,?,'fixture','ADMIN','ACTIVE',now())",
                                    actor,
                                    actor + "@example.test");
                            jdbc.update(
                                    "INSERT INTO curriculums(id,name,version) VALUES (?,'R07"
                                            + " synthetic','1')",
                                    curriculum);
                            jdbc.update(
                                    "INSERT INTO"
                                        + " levels(id,curriculum_id,name,description,sort_order)"
                                        + " VALUES (?,?,'R07 benchmark','',1)",
                                    level,
                                    curriculum);
                            jdbc.update(
                                    "INSERT INTO catalog_releases(id,level_id,version,status)"
                                            + " VALUES (?,?,'benchmark-1','DRAFT')",
                                    release,
                                    level);
                            jdbc.update(
                                    "INSERT INTO"
                                        + " content_level_drafts(release_id,level_id,name,description,sort_order)"
                                        + " VALUES (?,?,'R07 benchmark','',1)",
                                    release,
                                    level);
                            jdbc.update(
                                    "INSERT INTO"
                                        + " published_level_snapshots(release_id,level_id,curriculum_id,name,description,sort_order)"
                                        + " VALUES (?,?,?,'R07 benchmark','',1)",
                                    release,
                                    level,
                                    curriculum);

                            // 180 singles + 324 two-character words at 504 => 828 link occurrences.
                            int singles = words == 504 ? 180 : chars;
                            jdbc.update(
                                    """
CREATE TEMP TABLE r07_chars ON COMMIT DROP AS
SELECT i,md5('r07-char-'||i)::uuid AS id,chr(19968+i-1) AS hanzi
FROM generate_series(1,?::integer) i
""",
                                    chars);
                            jdbc.update(
                                    """
CREATE TEMP TABLE r07_words ON COMMIT DROP AS
SELECT i,md5('r07-word-'||i)::uuid AS id,
       ((i-1)%?::integer)+1 AS first_char,
       CASE WHEN i<=? THEN NULL ELSE ((i-1)/?::integer)+1 END AS second_char,
       CASE WHEN i=1 THEN 'needleunique' ELSE 'common sample '||i END AS meaning
FROM generate_series(1,?::integer) i
""",
                                    chars, singles, chars, words);
                            jdbc.update(
                                    "INSERT INTO characters(id,hanzi) SELECT id,hanzi FROM"
                                            + " r07_chars");
                            jdbc.update(
                                    """
INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
SELECT id,1,'[{"pinyin":"ā","meaningVi":"synthetic character"}]'::jsonb,'synthetic character',?
FROM r07_chars
""",
                                    actor);
                            jdbc.update("INSERT INTO words(id) SELECT id FROM r07_words");
                            jdbc.update(
                                    """
INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning)
SELECT w.id,1,a.hanzi||coalesce(b.hanzi,''),CASE WHEN b.id IS NULL THEN 'ā' ELSE 'ā ā' END,
w.meaning,a.hanzi||coalesce(b.hanzi,''),CASE WHEN b.id IS NULL THEN 'a' ELSE 'aa' END,w.meaning
FROM r07_words w JOIN r07_chars a ON a.i=w.first_char LEFT JOIN r07_chars b ON b.i=w.second_char
""");
                            jdbc.update(
                                    """
INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
SELECT w.id,1,0,c.id,1,'ā' FROM r07_words w JOIN r07_chars c ON c.i=w.first_char
UNION ALL
SELECT w.id,1,1,c.id,1,'ā' FROM r07_words w JOIN r07_chars c ON c.i=w.second_char
""");
                            jdbc.update(
                                    "INSERT INTO release_words(release_id,word_id,revision_no)"
                                            + " SELECT ?,id,1 FROM r07_words",
                                    release);
                            jdbc.update(
                                    "INSERT INTO"
                                        + " release_character_revisions(release_id,character_id,character_revision_no)"
                                        + " SELECT ?,id,1 FROM r07_chars",
                                    release);
                            long links = 2L * words - singles;
                            jdbc.update(
                                    """
INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,kind,sealed_by,word_count,character_count,link_count)
VALUES (?,1,?,1,'MANAGED',?,?,?,?)
""",
                                    release,
                                    digest,
                                    actor,
                                    words,
                                    chars,
                                    links);
                            jdbc.update(
                                    "UPDATE content_level_drafts SET closed_at=now() WHERE"
                                            + " release_id=?",
                                    release);
                            jdbc.update(
                                    """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,evidence_reference,reason,actor_id)
VALUES (?,?,?,'CLEARED','synthetic benchmark only','test',?)
""",
                                    UUID.randomUUID(),
                                    release,
                                    digest,
                                    actor);
                            resetStats();
                            long start = System.nanoTime();
                            new JdbcReleaseSearchProjection(jdbc, json).buildProjection(release);
                            long buildMillis = (System.nanoTime() - start) / 1_000_000;
                            long keyCount =
                                    jdbc.queryForObject(
                                            "SELECT key_count FROM dictionary_search_projections"
                                                    + " WHERE release_id=?",
                                            Long.class,
                                            release);
                            var insertStats =
                                    jdbc.queryForObject(
                                            """
SELECT coalesce(sum(calls),0)::bigint AS calls,coalesce(sum(rows),0)::bigint AS rows
FROM pg_stat_statements WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
AND query ILIKE 'INSERT INTO dictionary_search_keys(%'
""",
                                            (r, n) ->
                                                    new long[] {
                                                        r.getLong("calls"), r.getLong("rows")
                                                    });
                            assertThat(insertStats[1]).isEqualTo(keyCount);
                            assertThat(insertStats[0]).isPositive().isLessThan(keyCount);
                            assertThat(insertStats[0] * 500).isGreaterThanOrEqualTo(keyCount);
                            long activateStart = System.nanoTime();
                            jdbc.update(
                                    "UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?",
                                    release);
                            long activationMillis = (System.nanoTime() - activateStart) / 1_000_000;
                            return new Fixture(
                                    jdbc.queryForObject(
                                            "SELECT id FROM r07_words WHERE i=1", UUID.class),
                                    jdbc.queryForObject(
                                            "SELECT id FROM r07_chars WHERE i=1", UUID.class),
                                    links,
                                    buildMillis,
                                    keyCount,
                                    insertStats[0],
                                    insertStats[1],
                                    activationMillis);
                        });
    }

    private void assertBroadPageOracle(HttpClient client, String broad, int words)
            throws Exception {
        // Independent fixture oracle: all but word 1 have the same VI prefix rank.
        // Derive expected stable IDs directly from the seed sequence, not search keys.
        for (int page : List.of(0, words / 40, (words - 2) / 20, (words + 18) / 20)) {
            List<UUID> expected =
                    jdbc.queryForList(
                            """
SELECT md5('r07-word-'||i)::uuid FROM generate_series(2,?::integer) i
ORDER BY 1 LIMIT 20 OFFSET ?
""",
                            UUID.class,
                            words,
                            (long) page * 20);
            var response = send(client, broad + "&size=20&page=" + page);
            assertThat(response.statusCode()).isEqualTo(200);
            var result = json.readTree(response.body());
            assertThat(result.path("totalElements").asLong()).isEqualTo(words - 1L);
            assertThat(result.path("items").size()).isEqualTo(expected.size());
            for (int index = 0; index < expected.size(); index++) {
                var item = result.path("items").get(index);
                assertThat(item.path("id").asText()).isEqualTo(expected.get(index).toString());
                assertThat(item.path("type").asText()).isEqualTo("WORD");
                assertThat(item.path("revisionNo").asInt()).isEqualTo(1);
                assertThat(item.path("releaseId").asText()).isEqualTo(release.toString());
                assertThat(item.path("matchType").asText()).isEqualTo("VI_PREFIX");
            }
        }
        System.out.println("R0708_ORACLE " + words + " broad first/deep/last/empty pages passed");
    }

    private void assertSingleLetterOracle(HttpClient client, String path, int words, int chars)
            throws Exception {
        int singles = words == 504 ? 180 : chars;
        long total = (long) words + chars;
        for (int page :
                List.of(
                        0,
                        1,
                        (words + chars) / 40,
                        (words + chars - 1) / 20,
                        (words + chars + 19) / 20)) {
            var expected =
                    jdbc.queryForList(
                            """
SELECT id,entity_type,match_type FROM (
    SELECT md5('r07-word-'||i)::uuid AS id,'WORD' AS entity_type,
        CASE WHEN i<=? THEN 900 ELSE 700 END AS score,
        CASE WHEN i<=? THEN 'PINYIN_PLAIN_EXACT' ELSE 'PINYIN_PLAIN_PREFIX' END AS match_type
    FROM generate_series(1,?::integer) i
    UNION ALL
    SELECT md5('r07-char-'||i)::uuid,'CHARACTER',900,'PINYIN_PLAIN_EXACT'
    FROM generate_series(1,?::integer) i
) rows ORDER BY score DESC,entity_type DESC,id LIMIT 20 OFFSET ?
""",
                            singles,
                            singles,
                            words,
                            chars,
                            (long) page * 20);
            var response = send(client, path + "&size=20&page=" + page);
            assertThat(response.statusCode()).isEqualTo(200);
            var result = json.readTree(response.body());
            assertThat(result.path("totalElements").asLong()).isEqualTo(total);
            assertThat(result.path("items").size()).isEqualTo(expected.size());
            for (int i = 0; i < expected.size(); i++) {
                var item = result.path("items").get(i);
                var row = expected.get(i);
                assertThat(item.path("id").asText()).isEqualTo(row.get("id").toString());
                assertThat(item.path("type").asText()).isEqualTo(row.get("entity_type"));
                assertThat(item.path("matchType").asText()).isEqualTo(row.get("match_type"));
                assertThat(item.path("revisionNo").asInt()).isEqualTo(1);
                assertThat(item.path("releaseId").asText()).isEqualTo(release.toString());
            }
        }
        System.out.println("R0709_ORACLE " + words + " mixed type/rank pages passed");
    }

    private JsonNode explain(String term, int page) throws Exception {
        return explain(term, page, Boolean.getBoolean("r4.existsGuard"));
    }

    private JsonNode explain(String term, int page, boolean guard) throws Exception {
        // Capture the exact SQL and bind values used by the repository; no hand-written proxy plan.
        class Capture extends JdbcTemplate {
            String rankedSql;
            Object[] bindings;

            Capture() {
                super(source);
            }

            @Override
            public <T> T query(String sql, ResultSetExtractor<T> extractor, Object... args) {
                if (sql.startsWith("WITH needles")) {
                    rankedSql = sql;
                    bindings = args.clone();
                }
                return super.query(sql, extractor, args);
            }
        }
        var capture = new Capture();
        new JdbcDictionaryRepository(capture, json, guard)
                .search(new CatalogSearch(term, null, null, page, 20, release), "ALL");
        assertThat(capture.rankedSql).isNotBlank();
        var transaction = new TransactionTemplate(transactions);
        transaction.setReadOnly(true);
        String plan =
                transaction.execute(
                        status -> {
                            int memory = Integer.getInteger("r4.workMemMiB", 0);
                            if (memory == 8 || memory == 16) {
                                jdbc.execute("SET LOCAL work_mem = '" + memory + "MB'");
                            }
                            return jdbc.queryForObject(
                                    "EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON) "
                                            + capture.rankedSql,
                                    String.class,
                                    capture.bindings);
                        });
        return json.readTree(plan);
    }

    private Map<String, Object> summarizePlans(int words, Map<String, JsonNode> plans)
            throws Exception {
        var summaries = new LinkedHashMap<String, Object>();
        for (var entry : plans.entrySet()) {
            var document = entry.getValue().get(0);
            var root = document.get("Plan");
            var summary = new LinkedHashMap<String, Object>();
            summary.put("executionMs", document.path("Execution Time").asDouble());
            summary.put("rightsScanLoops", rightsScanLoops(root));
            summary.put("membershipScanLoops", membershipScanLoops(root));
            summary.put("keyScanLoops", keyScanLoops(root));
            summary.put("keyScanNodes", keyScanNodes(root));
            summary.put("sharedHitBlocks", root.path("Shared Hit Blocks").asLong());
            summary.put("sharedReadBlocks", root.path("Shared Read Blocks").asLong());
            summary.put("tempReadBlocks", root.path("Temp Read Blocks").asLong());
            summary.put("tempWrittenBlocks", root.path("Temp Written Blocks").asLong());
            var indexAccess = new ArrayList<Map<String, Object>>();
            collectIndexAccess(root, indexAccess);
            summary.put("indexAccess", indexAccess);
            summaries.put(entry.getKey(), summary);
            System.out.println(
                    "R0701_PLAN "
                            + words
                            + " "
                            + entry.getKey()
                            + " "
                            + json.writeValueAsString(summary));
            // One scoped release. Empty matches may allow PostgreSQL to skip scope execution.
            assertThat(rightsScanLoops(root)).as(entry.getKey()).isBetween(0L, 1L);
            assertThat(membershipScanLoops(root)).as(entry.getKey()).isZero();
            // All benchmark terms are unmarked ASCII; normalized needles are identical.
            assertThat(keyScanNodes(root)).as(entry.getKey()).isBetween(0L, 1L);
        }
        return summaries;
    }

    private Map<String, Long> ginStats() {
        return jdbc.queryForObject(
                """
SELECT pending_pages,pending_tuples,pg_relation_size('dictionary_search_grams_idx') AS index_bytes
FROM pgstatginindex('dictionary_search_grams_idx')
""",
                (r, i) ->
                        Map.of(
                                "pending_pages",
                                r.getLong("pending_pages"),
                                "pending_tuples",
                                r.getLong("pending_tuples"),
                                "index_bytes",
                                r.getLong("index_bytes")));
    }

    private static void collectIndexAccess(JsonNode node, List<Map<String, Object>> access) {
        if (node.path("Index Name").asText().startsWith("dictionary_search")
                || node.path("Relation Name").asText().equals("dictionary_search_keys")) {
            var row = new LinkedHashMap<String, Object>();
            row.put("node", node.path("Node Type").asText());
            row.put("index", node.path("Index Name").asText());
            row.put("actualRowsPerLoop", node.path("Actual Rows").asDouble());
            row.put("loops", node.path("Actual Loops").asLong());
            row.put("planRows", node.path("Plan Rows").asLong());
            row.put("sharedHitBlocks", node.path("Shared Hit Blocks").asLong());
            row.put("rowsRemovedByFilterPerLoop", node.path("Rows Removed by Filter").asDouble());
            row.put(
                    "rowsRemovedByIndexRecheckPerLoop",
                    node.path("Rows Removed by Index Recheck").asDouble());
            row.put("lossyHeapBlocks", node.path("Lossy Heap Blocks").asLong());
            access.add(row);
        }
        for (JsonNode child : node.path("Plans")) {
            collectIndexAccess(child, access);
        }
    }

    private static long keyScanNodes(JsonNode node) {
        long count =
                "dictionary_search_keys".equals(node.path("Relation Name").asText())
                                && node.path("Actual Loops").asLong() > 0
                        ? 1
                        : 0;
        for (JsonNode child : node.path("Plans")) {
            count += keyScanNodes(child);
        }
        return count;
    }

    private static long keyScanLoops(JsonNode node) {
        long loops =
                "dictionary_search_keys".equals(node.path("Relation Name").asText())
                        ? node.path("Actual Loops").asLong()
                        : 0;
        for (JsonNode child : node.path("Plans")) {
            loops += keyScanLoops(child);
        }
        return loops;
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

    private static long rightsScanLoops(JsonNode node) {
        long loops =
                "release_distribution_decisions".equals(node.path("Relation Name").asText())
                        ? node.path("Actual Loops").asLong()
                        : 0;
        for (JsonNode child : node.path("Plans")) {
            loops += rightsScanLoops(child);
        }
        return loops;
    }

    private Map<String, Object> measureAdminHistory() throws Exception {
        // Preserve baseline fixture: one populated managed release, 99 empty legacy rows.
        for (int i = 0; i < 99; i++) {
            jdbc.update(
                    "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                            + " (?,?,?,'RETIRED')",
                    UUID.randomUUID(),
                    level,
                    "history-" + i);
        }
        var result = new LinkedHashMap<String, Object>();
        result.putAll(historyMeasurements("baseline-shape"));
        // Additional mixed history: 10 legacy releases with 10 real pinned members each.
        // No live rights/media fabricated; production-like mixed media covered by HTTP regression.
        jdbc.update(
                """
INSERT INTO release_words(release_id,word_id,revision_no)
SELECT h.id,w.word_id,w.revision_no
FROM (SELECT id FROM catalog_releases WHERE level_id=? AND status='RETIRED' ORDER BY id LIMIT 10) h
CROSS JOIN (SELECT word_id,revision_no FROM release_words WHERE release_id=? ORDER BY word_id LIMIT 10) w
""",
                level,
                release);
        jdbc.execute("ANALYZE");
        result.put("mixedHistory", historyMeasurements("mixed-history"));
        return result;
    }

    private Map<String, Object> historyMeasurements(String fixture) throws Exception {
        class Capture extends JdbcTemplate {
            String sql;
            Object[] bindings;

            Capture() {
                super(source);
            }

            @Override
            public <T> List<T> query(String statement, RowMapper<T> mapper, Object... args) {
                sql = statement;
                bindings = args.clone();
                return super.query(statement, mapper, args);
            }
        }
        var capture = new Capture();
        var repository = new JdbcReleaseCommandRepository(capture);
        var result = new LinkedHashMap<String, Object>();
        for (int size : List.of(1, 20, 100)) {
            var expected = repository.list(level, 0, size);
            assertThat(expected.items()).hasSize(size);
            assertThat(expected.totalElements()).isEqualTo(100);
            assertThat(capture.sql).contains("unsealed_members AS MATERIALIZED");
            var plan =
                    json.readTree(
                            jdbc.queryForObject(
                                    "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + capture.sql,
                                    String.class,
                                    capture.bindings));
            var times = new ArrayList<Long>();
            long calls = 0;
            for (int sample = 0; sample < 5; sample++) {
                resetStats();
                long start = System.nanoTime();
                var page = repository.list(level, 0, size);
                times.add(System.nanoTime() - start);
                long queries = selectCalls();
                assertThat(queries).isEqualTo(1);
                calls += queries;
                assertThat(page).isEqualTo(expected);
            }
            times.sort(Long::compareTo);
            var root = plan.get(0).get("Plan");
            var summary = new LinkedHashMap<String, Object>();
            summary.put("fixture", fixture);
            summary.put("pageSize", size);
            summary.put("samples", times.size());
            summary.put("sqlCalls", calls / times.size());
            summary.put("elapsedMs", percentile(times, 0.5));
            summary.put("p95Ms", percentile(times, 0.95));
            summary.put("planExecutionMs", plan.get(0).path("Execution Time").asDouble());
            summary.put("sharedHitBlocks", root.path("Shared Hit Blocks").asLong());
            summary.put("tempWrittenBlocks", root.path("Temp Written Blocks").asLong());
            System.out.println("R0705_HISTORY " + fixture + " " + json.writeValueAsString(summary));
            summary.put("plan", plan);
            result.put(String.valueOf(size), summary);
        }
        var empty = repository.list(level, 100, 100);
        assertThat(empty.items()).isEmpty();
        assertThat(empty.totalElements()).isEqualTo(100);
        return result;
    }

    private HttpResponse<byte[]> send(HttpClient client, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private List<Sample> load(HttpClient client, String path, int workers, int seconds)
            throws Exception {
        return load(client, path, workers, seconds, null);
    }

    private List<Sample> load(
            HttpClient client, String path, int workers, int seconds, byte[] expected)
            throws Exception {
        var ready = new CountDownLatch(workers);
        var go = new CountDownLatch(1);
        var deadline = new java.util.concurrent.atomic.AtomicLong();
        try (var executor = Executors.newFixedThreadPool(workers)) {
            var tasks = new ArrayList<java.util.concurrent.Future<List<Sample>>>();
            for (int i = 0; i < workers; i++) {
                tasks.add(
                        executor.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    var samples = new ArrayList<Sample>();
                                    while (System.nanoTime() < deadline.get()) {
                                        long start = System.nanoTime();
                                        int status = 0;
                                        int bytes = 0;
                                        String error = null;
                                        try {
                                            var response = send(client, path);
                                            status = response.statusCode();
                                            bytes = response.body().length;
                                            if (status == 200
                                                    && expected != null
                                                    && !java.util.Arrays.equals(
                                                            expected, response.body())) {
                                                status = 0;
                                                error = "PARITY_MISMATCH";
                                            }
                                        } catch (java.io.IOException failure) {
                                            // Record the exception type without disclosing response
                                            // contents.
                                            error = failure.getClass().getSimpleName();
                                        }
                                        samples.add(
                                                new Sample(
                                                        System.nanoTime() - start,
                                                        status,
                                                        bytes,
                                                        error));
                                    }
                                    return samples;
                                }));
            }
            try {
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                deadline.set(System.nanoTime() + Duration.ofSeconds(seconds).toNanos());
            } finally {
                go.countDown();
            }
            var all = new ArrayList<Sample>();
            for (var task : tasks) {
                all.addAll(task.get(seconds + 20L, TimeUnit.SECONDS));
            }
            return all;
        }
    }

    private void resetStats() {
        jdbc.execute("SELECT pg_stat_statements_reset()");
    }

    private long selectCalls() {
        return jdbc.queryForObject(
                """
SELECT coalesce(sum(calls),0)::bigint FROM pg_stat_statements
WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
AND query ~* '^(select|with)' AND query NOT ILIKE '%pg_stat_statements%'
""",
                Long.class);
    }

    private static PoolPoint poolPoint(HikariDataSource pool) {
        var bean = pool.getHikariPoolMXBean();
        return new PoolPoint(
                bean.getActiveConnections(),
                bean.getIdleConnections(),
                bean.getThreadsAwaitingConnection(),
                bean.getTotalConnections());
    }

    private static void awaitFullPool(HikariDataSource pool) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (poolPoint(pool).total() < pool.getMaximumPoolSize()
                && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        assertThat(poolPoint(pool).total()).isEqualTo(pool.getMaximumPoolSize());
    }

    private static void awaitIdle(HikariDataSource pool) throws InterruptedException {
        // HTTP timeouts may leave DB work executing; do not contaminate the next workload.
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        int quiet = 0;
        while (System.nanoTime() < deadline) {
            var point = poolPoint(pool);
            quiet = point.active() == 0 && point.pending() == 0 ? quiet + 1 : 0;
            if (quiet >= 5) return;
            Thread.sleep(50);
        }
        throw new IllegalStateException("Connection pool did not drain after workload");
    }

    private PoolSnapshot poolSnapshot(HikariDataSource pool) {
        String name = pool.getPoolName();
        Timer acquire = meters.find("hikaricp.connections.acquire").tag("pool", name).timer();
        Timer usage = meters.find("hikaricp.connections.usage").tag("pool", name).timer();
        Counter timeout = meters.find("hikaricp.connections.timeout").tag("pool", name).counter();
        assertThat(acquire).as("Hikari acquisition timer").isNotNull();
        assertThat(usage).as("Hikari usage timer").isNotNull();
        assertThat(timeout).as("Hikari timeout counter").isNotNull();
        return new PoolSnapshot(
                acquire.count(),
                acquire.totalTime(TimeUnit.MILLISECONDS),
                usage.count(),
                usage.totalTime(TimeUnit.MILLISECONDS),
                timeout.count());
    }

    private static Map<String, Object> poolMetrics(
            PoolSnapshot before, PoolSnapshot after, List<PoolPoint> points) {
        var result = new LinkedHashMap<String, Object>();
        long acquires = after.acquires() - before.acquires();
        long usages = after.usages() - before.usages();
        result.put("acquisitions", acquires);
        result.put(
                "meanAcquireMs",
                acquires == 0 ? null : (after.acquireMs() - before.acquireMs()) / acquires);
        result.put(
                "meanUsageMs", usages == 0 ? null : (after.usageMs() - before.usageMs()) / usages);
        result.put("connectionTimeouts", after.timeouts() - before.timeouts());
        result.put("samples", points.size());
        result.put("meanActive", points.stream().mapToInt(PoolPoint::active).average().orElse(0));
        result.put("maxActive", points.stream().mapToInt(PoolPoint::active).max().orElse(0));
        result.put("meanPending", points.stream().mapToInt(PoolPoint::pending).average().orElse(0));
        result.put("maxPending", points.stream().mapToInt(PoolPoint::pending).max().orElse(0));
        result.put("maxTotal", points.stream().mapToInt(PoolPoint::total).max().orElse(0));
        result.put(
                "pendingSampleFraction",
                points.isEmpty()
                        ? null
                        : (double) points.stream().filter(p -> p.pending() > 0).count()
                                / points.size());
        return result;
    }

    private String dbFile(String path) {
        try {
            var result = db.execInContainer("cat", path);
            return result.getExitCode() == 0 ? result.getStdout().strip() : null;
        } catch (java.io.IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during DB diagnostics", e);
        }
    }

    private DbResources dbResources() {
        String cpu = dbFile("/sys/fs/cgroup/cpu.stat");
        Long nanos = null;
        if (cpu != null) {
            for (String line : cpu.lines().toList()) {
                if (line.startsWith("usage_usec ")) {
                    nanos = Long.parseLong(line.substring("usage_usec ".length())) * 1000L;
                }
            }
        }
        if (nanos == null) {
            nanos = numericFile("/sys/fs/cgroup/cpuacct/cpuacct.usage");
        }
        Long memory = numericFile("/sys/fs/cgroup/memory.current");
        if (memory == null) memory = numericFile("/sys/fs/cgroup/memory/memory.usage_in_bytes");
        return new DbResources(nanos, memory);
    }

    private Long numericFile(String path) {
        String value = dbFile(path);
        return value != null && value.matches("[0-9]+") ? Long.valueOf(value) : null;
    }

    private double sqlExecutionMs() {
        return jdbc.queryForObject(
                """
SELECT coalesce(sum(total_exec_time),0)::double precision FROM pg_stat_statements
WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
AND query ~* '^(select|with)' AND query NOT ILIKE '%pg_stat_statements%'
""",
                Double.class);
    }

    private static long processCpu() {
        return ((com.sun.management.OperatingSystemMXBean)
                        ManagementFactory.getOperatingSystemMXBean())
                .getProcessCpuTime();
    }

    private Map<String, Object> summarize(
            Scenario scenario,
            int workers,
            double elapsed,
            List<Sample> samples,
            long calls,
            long cpuNanos,
            long heapBefore) {
        var counts = new TreeMap<Integer, Long>();
        samples.forEach(s -> counts.merge(s.status(), 1L, Long::sum));
        var times =
                samples.stream()
                        .filter(s -> s.status() == 200)
                        .map(Sample::nanos)
                        .sorted()
                        .toList();
        double error = samples.isEmpty() ? 1 : 1 - (double) times.size() / samples.size();
        var row = new LinkedHashMap<String, Object>();
        row.put("scenario", scenario.name());
        row.put("workers", workers);
        row.put("elapsedSeconds", elapsed);
        row.put("requests", samples.size());
        row.put("statuses", counts);
        var failures = new TreeMap<String, Long>();
        samples.stream()
                .filter(s -> s.failure() != null)
                .forEach(s -> failures.merge(s.failure(), 1L, Long::sum));
        row.put("clientFailures", failures);
        row.put(
                "attemptP95Ms",
                percentile(samples.stream().map(Sample::nanos).sorted().toList(), 0.95));
        row.put("errorRate", error);
        row.put("requestsPerSecond", samples.size() / elapsed);
        row.put("successPerSecond", times.size() / elapsed);
        row.put("p50Ms", percentile(times, 0.50));
        row.put("p95Ms", percentile(times, 0.95));
        row.put("p99Ms", percentile(times, 0.99));
        row.put("meanResponseBytes", samples.stream().mapToInt(Sample::bytes).average().orElse(0));
        row.put("selectCalls", calls);
        row.put(
                "meanSelectCallsPerAttempt",
                samples.isEmpty() ? null : (double) calls / samples.size());
        row.put("sqlBudget", scenario.sqlBudget());
        row.put("p95TargetMs", scenario.p95Target() == 0 ? null : scenario.p95Target());
        row.put(
                "p95TargetMet",
                scenario.p95Target() == 0 || workers != 20 || times.isEmpty()
                        ? null
                        : percentile(times, 0.95) <= scenario.p95Target());
        row.put("errorTargetMet", error < 0.01);
        row.put("jvmCpuSeconds", cpuNanos / 1e9);
        row.put("jvmHeapBeforeBytes", heapBefore);
        row.put(
                "jvmHeapAfterBytes",
                ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        return row;
    }

    private static Double percentile(List<Long> values, double q) {
        return values.isEmpty()
                ? null
                : values.get(Math.max(0, (int) Math.ceil(q * values.size()) - 1)) / 1e6;
    }
}
