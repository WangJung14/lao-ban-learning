package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.laoban.ingestion.application.port.in.ImportExecutionService;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

@Testcontainers
@SpringBootTest(
        properties = {
            "identity.enabled=true",
            "media.storage.enabled=true",
            "identity.otp-secret=synthetic-test-key-not-for-production-123",
            "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"
        })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReleaseConcurrencyIntegrationTest extends MediaApiTestSupport {
    private static final Path ROOT = temporaryRoot();

    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", db::getJdbcUrl);
        registry.add("DB_USERNAME", db::getUsername);
        registry.add("DB_PASSWORD", db::getPassword);
        registry.add("media.storage.root", ROOT::toString);
    }

    @Autowired ImportExecutionService importExecution;

    private record Fixture(
            String admin,
            String user,
            String levelId,
            String firstDraft,
            String topicId,
            String wordId,
            String charId,
            UUID audio,
            UUID stroke,
            byte[] audioBytes,
            byte[] strokeBytes) {
        String levelPath() {
            return "/api/v1/admin/levels/" + levelId;
        }

        String mediaPath() {
            return "/api/v1/media/" + audio + "/content";
        }
    }

    private Fixture createFixture(String hanzi) throws Exception {
        return createFixture(hanzi, null, null);
    }

    private Fixture createFixture(String hanzi, String existingCurriculum, UUID sharedAudio)
            throws Exception {
        String admin = token("ADMIN");
        String user = token("USER");
        String prefix = "/api/v1/admin";
        byte[] audioBytes = frames();
        byte[] strokeBytes =
                "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID audio =
                sharedAudio == null
                        ? uploadFixture(admin, audioBytes, "MP3", "NATIVE", "r05-audio-" + hanzi)
                        : sharedAudio;
        UUID stroke =
                uploadFixture(
                        admin,
                        strokeBytes,
                        "HANZI_WRITER_JSON",
                        "MANUAL",
                        "release-stroke-" + hanzi,
                        hanzi);
        if (sharedAudio == null) {
            approve(admin, audio);
        }
        approve(admin, stroke);
        String curriculumId = existingCurriculum;
        if (curriculumId == null) {
            var curriculum =
                    call(
                            admin,
                            "POST",
                            prefix + "/curriculums",
                            Map.of(
                                    "code",
                                    "R_" + UUID.randomUUID().toString().substring(0, 8),
                                    "name",
                                    "Release fixture " + hanzi,
                                    "version",
                                    "1"),
                            201);
            curriculumId = curriculum.get("id").asText();
        }
        var level =
                call(
                        admin,
                        "POST",
                        prefix + "/levels",
                        Map.of(
                                "curriculumId",
                                curriculumId,
                                "code",
                                "L_" + UUID.randomUUID().toString().substring(0, 8),
                                "name",
                                "Original level",
                                "sortOrder",
                                existingCurriculum == null ? 1 : 2,
                                "targetVocabularyCount",
                                1),
                        201);
        String levelId = level.get("id").asText();
        String firstDraft = level.get("draftId").asText();
        var topic =
                call(
                        admin,
                        "POST",
                        prefix + "/topics",
                        Map.of(
                                "levelId",
                                levelId,
                                "draftId",
                                firstDraft,
                                "code",
                                "TEST",
                                "name",
                                "Frozen topic",
                                "nameZh",
                                "测试",
                                "description",
                                "Fixture",
                                "sortOrder",
                                1),
                        201);
        String topicId = topic.get("id").asText();
        var word =
                call(
                        admin,
                        "POST",
                        prefix + "/words",
                        Map.of(
                                "draftId",
                                firstDraft,
                                "hanzi",
                                hanzi.repeat(2),
                                "pinyin",
                                "chángcháng",
                                "meaningVi",
                                "Synthetic original",
                                "topicIds",
                                java.util.List.of(topicId)),
                        201);
        String wordId = word.get("id").asText();
        String wordPath = prefix + "/words/" + wordId;
        var character =
                call(
                        admin,
                        "POST",
                        prefix + "/characters",
                        Map.of(
                                "hanzi",
                                hanzi,
                                "readings",
                                java.util.List.of(
                                        Map.of(
                                                "pinyin",
                                                "cháng",
                                                "meaningVi",
                                                "Synthetic reading")),
                                "meaningVi",
                                "Synthetic character",
                                "strokeCount",
                                1),
                        201);
        String charId = character.get("id").asText();
        call(
                admin,
                "PUT",
                prefix + "/characters/" + charId + "/stroke-data",
                Map.of(
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(Map.of("assetId", stroke, "strokeVersion", "fixture"))),
                200);
        call(
                admin,
                "PUT",
                wordPath + "/audio",
                Map.of(
                        "draftId",
                        firstDraft,
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(
                                Map.of(
                                        "assetId",
                                        audio,
                                        "reading",
                                        "chángcháng",
                                        "locale",
                                        "cmn",
                                        "isDefault",
                                        true))),
                200);
        call(
                admin,
                "PUT",
                wordPath + "/characters",
                Map.of(
                        "draftId",
                        firstDraft,
                        "expectedRevisionNo",
                        2,
                        "characters",
                        java.util.List.of(
                                Map.of("characterId", charId, "position", 0, "reading", "cháng"),
                                Map.of("characterId", charId, "position", 1, "reading", "cháng"))),
                200);
        return new Fixture(
                admin,
                user,
                levelId,
                firstDraft,
                topicId,
                wordId,
                charId,
                audio,
                stroke,
                audioBytes,
                strokeBytes);
    }

    private String validatedImport(String admin, String draft) throws Exception {
        var submission =
                Map.of(
                        "schemaVersion",
                        "1.0",
                        "draftId",
                        draft,
                        "mode",
                        "CREATE_ONLY",
                        "source",
                        Map.of("name", "qa08-synthetic", "licenseReference", "internal"),
                        "items",
                        java.util.List.of(
                                Map.of(
                                        "hanzi", "龧",
                                        "pinyin", "shǔ",
                                        "meaning_vi", "Synthetic import fixture")));
        var response =
                mvc.perform(
                                post("/api/v1/admin/imports")
                                        .header("Authorization", "Bearer " + admin)
                                        .header("Idempotency-Key", UUID.randomUUID().toString())
                                        .contentType("application/json")
                                        .content(json.writeValueAsBytes(submission)))
                        .andExpect(status().isAccepted())
                        .andReturn()
                        .getResponse();
        String job = json.readTree(response.getContentAsString()).get("id").asText();
        var validated = call(admin, "POST", importPath(job) + "/validate", Map.of(), 200);
        assertThat(validated.get("status").asText()).isEqualTo("VALIDATED");
        return job;
    }

    private static String importPath(String job) {
        return "/api/v1/admin/imports/" + job;
    }

    @Autowired PlatformTransactionManager transactions;
    @Autowired DataSource dataSource;

    private record Prepared(
            Fixture fixture,
            String draft,
            String active,
            Map<String, Object> body,
            String contentDigest,
            String decisionId) {}

    private Prepared prepare(Fixture fixture, String draft, String active) throws Exception {
        String admin = fixture.admin();
        var release = call(admin, "GET", "/api/v1/admin/releases/" + draft, null, 200);
        if (release.get("version").asText().startsWith("draft-")) {
            call(
                    admin,
                    "PATCH",
                    "/api/v1/admin/releases/" + draft + "/version",
                    Map.of(
                            "expectedDraftVersion",
                            release.get("draftVersion").asLong(),
                            "version",
                            "release-1",
                            "reason",
                            "R05 fixture"),
                    200);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("draftId", draft);
        body.put(
                "expectedDraftVersion",
                call(admin, "GET", fixture.levelPath(), null, 200).get("rowVersion").asLong());
        body.put("expectedActiveReleaseId", active);
        var report = call(admin, "POST", fixture.levelPath() + "/publish-validation", body, 200);
        String digest = report.get("contentDigest").asText();
        var rights = new HashMap<String, Object>();
        rights.put("contentDigest", digest);
        rights.put("expectedDraftVersion", body.get("expectedDraftVersion"));
        rights.put("expectedDecisionId", null);
        rights.put("status", "CLEARED");
        rights.put("offlineAllowed", false);
        rights.put("evidenceReference", "Synthetic R05 fixture");
        rights.put("reason", "Test");
        var decision =
                call(
                        admin,
                        "POST",
                        "/api/v1/admin/releases/" + draft + "/text-rights",
                        rights,
                        201);
        var approved = call(admin, "POST", fixture.levelPath() + "/publish-validation", body, 200);
        assertThat(approved.get("valid").asBoolean()).as("valid fixture " + approved).isTrue();
        body.put("validationDigest", approved.get("validationDigest").asText());
        body.put("reason", "R05 publication");
        return new Prepared(fixture, draft, active, body, digest, decision.get("id").asText());
    }

    private Prepared initial(String hanzi) throws Exception {
        var fixture = createFixture(hanzi);
        return prepare(fixture, fixture.firstDraft(), null);
    }

    private Prepared replacement(Prepared previous, String version) throws Exception {
        var fixture = previous.fixture();
        var draft =
                call(
                        fixture.admin(),
                        "POST",
                        fixture.levelPath() + "/drafts",
                        Map.of("version", version),
                        201);
        return prepare(fixture, draft.get("draftId").asText(), previous.draft());
    }

    private int response(String actor, String method, String path, Object body) throws Exception {
        return mvc.perform(
                        request(HttpMethod.valueOf(method), path)
                                .header("Authorization", "Bearer " + actor)
                                .contentType("application/json")
                                .content(json.writeValueAsBytes(body)))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private int publish(Prepared p) throws Exception {
        return response(
                p.fixture().admin(), "POST", p.fixture().levelPath() + "/publish", p.body());
    }

    private int rollback(Prepared target, String expected) throws Exception {
        return response(
                target.fixture().admin(),
                "POST",
                target.fixture().levelPath() + "/rollback",
                Map.of(
                        "targetReleaseId",
                        target.draft(),
                        "expectedActiveReleaseId",
                        expected,
                        "reason",
                        "R05 rollback"));
    }

    private static int invoke(Callable<Integer> operation) {
        try {
            return operation.call();
        } catch (Exception e) {
            throw new IllegalStateException("Concurrent operation failed", e);
        }
    }

    private int pid() {
        return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    private int waitForBlockedSession(int blocker, Future<?> operation) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            var blocked =
                    jdbc.queryForList(
                            "SELECT pid FROM pg_stat_activity WHERE ?=ANY(pg_blocking_pids(pid))",
                            Integer.class,
                            blocker);
            if (!blocked.isEmpty()) {
                assertThat(blocked).hasSize(1);
                return blocked.getFirst();
            }
            if (operation.isDone()) {
                throw new AssertionError(
                        "Operation finished without waiting on PostgreSQL PID "
                                + blocker
                                + ": "
                                + operation.get());
            }
            Thread.sleep(25);
        }
        throw new AssertionError("No observed PostgreSQL lock wait on PID " + blocker);
    }

    /**
     * Hold the winning real application transaction open after its successful operation. Start the
     * contender only then, and require pg_blocking_pids evidence before commit.
     */
    private int race(Callable<Integer> winner, int expectedWinner, Callable<Integer> contender)
            throws Exception {
        var held = new CompletableFuture<Integer>();
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first =
                    pool.submit(
                            () -> {
                                try {
                                    return new TransactionTemplate(transactions)
                                            .execute(
                                                    tx -> {
                                                        int result = invoke(winner);
                                                        assertThat(result)
                                                                .isEqualTo(expectedWinner);
                                                        held.complete(pid());
                                                        try {
                                                            assertThat(
                                                                            release.await(
                                                                                    30,
                                                                                    TimeUnit
                                                                                            .SECONDS))
                                                                    .isTrue();
                                                        } catch (InterruptedException e) {
                                                            Thread.currentThread().interrupt();
                                                            throw new IllegalStateException(e);
                                                        }
                                                        return result;
                                                    });
                                } catch (RuntimeException | Error e) {
                                    held.completeExceptionally(e);
                                    throw e;
                                }
                            });
            try {
                int blocker = held.get(30, TimeUnit.SECONDS);
                var second = pool.submit(contender);
                int waiting = waitForBlockedSession(blocker, second);
                assertThat(waiting).isNotEqualTo(blocker);
                System.out.printf("R05 lock evidence: waiter=%d blocker=%d%n", waiting, blocker);
                release.countDown();
                assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo(expectedWinner);
                return second.get(30, TimeUnit.SECONDS);
            } finally {
                release.countDown();
                pool.shutdownNow();
            }
        }
    }

    private void assertActive(Prepared p) throws Exception {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT id FROM catalog_releases WHERE level_id=? AND"
                                        + " status='PUBLISHED'",
                                UUID.class,
                                UUID.fromString(p.fixture().levelId())))
                .isEqualTo(UUID.fromString(p.draft()));
        mvc.perform(get(p.fixture().levelPath().replace("/admin", "") + "/release"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(p.draft()));
    }

    private long count(String sql, String id) {
        return jdbc.queryForObject(sql, Long.class, UUID.fromString(id));
    }

    private long audit(Prepared p, String action) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND action=?",
                Long.class,
                UUID.fromString(p.draft()),
                action);
    }

    private void assertUnpublished(Prepared p) {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM catalog_releases WHERE id=?",
                                String.class,
                                UUID.fromString(p.draft())))
                .isEqualTo("DRAFT");
        assertThat(
                        count(
                                "SELECT count(*) FROM content_level_drafts WHERE release_id=? AND"
                                        + " closed_at IS NULL",
                                p.draft()))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM catalog_release_seals WHERE release_id=?",
                                p.draft()))
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM published_level_snapshots WHERE release_id=?",
                                p.draft()))
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM dictionary_search_projections WHERE"
                                        + " release_id=?",
                                p.draft()))
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM dictionary_search_keys WHERE release_id=?",
                                p.draft()))
                .isZero();
        assertThat(audit(p, "RELEASE_PUBLISHED")).isZero();
    }

    @Test
    void concurrentPublishWaitsAndRejectsStaleRequest() throws Exception {
        var p = initial("甴");
        String otherAdmin = token("ADMIN");
        assertThat(
                        race(
                                () -> publish(p),
                                200,
                                () ->
                                        response(
                                                otherAdmin,
                                                "POST",
                                                p.fixture().levelPath() + "/publish",
                                                p.body())))
                .isEqualTo(409);
        assertActive(p);
        assertThat(audit(p, "RELEASE_PUBLISHED")).isEqualTo(1);
    }

    @Test
    void vocabularyEditWinsAndInvalidatesPublicationEvidence() throws Exception {
        var p = initial("甶");
        var f = p.fixture();
        var edit =
                Map.of(
                        "draftId",
                        p.draft(),
                        "expectedRevisionNo",
                        3,
                        "hanzi",
                        "甶甶",
                        "pinyin",
                        "chángcháng",
                        "meaningVi",
                        "R05 edited",
                        "topicIds",
                        List.of(f.topicId()));
        assertThat(
                        race(
                                () ->
                                        response(
                                                f.admin(),
                                                "PATCH",
                                                "/api/v1/admin/words/" + f.wordId(),
                                                edit),
                                200,
                                () -> publish(p)))
                .isEqualTo(409);
        assertUnpublished(p);
        var word =
                call(
                        f.admin(),
                        "GET",
                        "/api/v1/admin/words/" + f.wordId() + "?draftId=" + p.draft(),
                        null,
                        200);
        assertThat(word.get("meaningVi").asText()).isEqualTo("R05 edited");
        assertThat(word.get("revisionNo").asInt()).isEqualTo(4);
    }

    @Test
    void publishWinsAndRejectsEditOfClosedDraft() throws Exception {
        var p = initial("甹");
        var f = p.fixture();
        var edit =
                Map.of(
                        "draftId",
                        p.draft(),
                        "expectedRevisionNo",
                        3,
                        "hanzi",
                        "甹甹",
                        "pinyin",
                        "chángcháng",
                        "meaningVi",
                        "Forbidden edit",
                        "topicIds",
                        List.of(f.topicId()));
        assertThat(
                        race(
                                () -> publish(p),
                                200,
                                () ->
                                        response(
                                                f.admin(),
                                                "PATCH",
                                                "/api/v1/admin/words/" + f.wordId(),
                                                edit)))
                .isEqualTo(404);
        assertActive(p);
        mvc.perform(get("/api/v1/words/" + f.wordId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meaningVi").value("Synthetic original"));
    }

    @Test
    void applyWinsAndQueuedImportBlocksPublication() throws Exception {
        var p = initial("甼");
        String job = validatedImport(p.fixture().admin(), p.draft());
        assertThat(
                        race(
                                () ->
                                        response(
                                                p.fixture().admin(),
                                                "POST",
                                                importPath(job) + "/apply",
                                                Map.of()),
                                202,
                                () -> publish(p)))
                .isEqualTo(409);
        assertUnpublished(p);
        var queued = call(p.fixture().admin(), "GET", importPath(job), null, 200);
        assertThat(queued.get("status").asText()).isEqualTo("QUEUED");
        assertThat(queued.get("committedItems").asInt()).isZero();
        call(p.fixture().admin(), "POST", importPath(job) + "/cancel", Map.of(), 200);
    }

    @Test
    void mediaRevocationWinsAndStalePublishCannotExposeContent() throws Exception {
        var p = initial("甽");
        var f = p.fixture();
        var revoke =
                Map.of("decision", "RESTRICTED", "reason", "R05 revoke", "expectedRowVersion", 3);
        assertThat(
                        race(
                                () ->
                                        response(
                                                f.admin(),
                                                "POST",
                                                "/api/v1/admin/media/" + f.audio() + "/rights",
                                                revoke),
                                200,
                                () -> publish(p)))
                .isEqualTo(409);
        assertUnpublished(p);
        mvc.perform(get(f.mediaPath())).andExpect(status().isNotFound());
    }

    @Test
    void textRevocationWinsAndStalePublishIsRejected() throws Exception {
        var p = initial("畀");
        var revoke =
                Map.of(
                        "contentDigest",
                        p.contentDigest(),
                        "expectedDraftVersion",
                        p.body().get("expectedDraftVersion"),
                        "expectedDecisionId",
                        p.decisionId(),
                        "status",
                        "RESTRICTED",
                        "offlineAllowed",
                        false,
                        "evidenceReference",
                        "Synthetic",
                        "reason",
                        "R05 revoke");
        assertThat(
                        race(
                                () ->
                                        response(
                                                p.fixture().admin(),
                                                "POST",
                                                "/api/v1/admin/releases/"
                                                        + p.draft()
                                                        + "/text-rights",
                                                revoke),
                                201,
                                () -> publish(p)))
                .isEqualTo(409);
        assertUnpublished(p);
    }

    @Test
    void rollbackWinsAgainstPublicationAndConcurrentRollback() throws Exception {
        var first = initial("畁");
        assertThat(publish(first)).isEqualTo(200);
        var second = replacement(first, "release-2");
        assertThat(publish(second)).isEqualTo(200);
        var third = replacement(second, "release-3");
        assertThat(race(() -> rollback(first, second.draft()), 200, () -> publish(third)))
                .isEqualTo(409);
        assertActive(first);
        assertUnpublished(third);
        String otherAdmin = token("ADMIN");
        assertThat(
                        race(
                                () -> rollback(second, first.draft()),
                                200,
                                () ->
                                        response(
                                                otherAdmin,
                                                "POST",
                                                second.fixture().levelPath() + "/rollback",
                                                Map.of(
                                                        "targetReleaseId",
                                                        second.draft(),
                                                        "expectedActiveReleaseId",
                                                        first.draft(),
                                                        "reason",
                                                        "Concurrent rollback"))))
                .isEqualTo(409);
        assertActive(second);
        assertThat(audit(second, "RELEASE_ROLLED_BACK")).isEqualTo(1);
    }

    @Test
    void differentLevelsSharingAssetSerializeWithoutDeadlock() throws Exception {
        var first = initial("畂");
        String curriculum =
                jdbc.queryForObject(
                                "SELECT curriculum_id FROM levels WHERE id=?",
                                UUID.class,
                                UUID.fromString(first.fixture().levelId()))
                        .toString();
        var other = createFixture("畃", curriculum, first.fixture().audio());
        var second = prepare(other, other.firstDraft(), null);
        assertThat(race(() -> publish(first), 200, () -> publish(second))).isEqualTo(200);
        assertActive(first);
        assertActive(second);
        assertThat(audit(first, "RELEASE_PUBLISHED")).isEqualTo(1);
        assertThat(audit(second, "RELEASE_PUBLISHED")).isEqualTo(1);
    }

    @Test
    void publishWinsAndImportApplyCannotQueueOnClosedDraft() throws Exception {
        var p = initial("畈");
        String job = validatedImport(p.fixture().admin(), p.draft());
        assertThat(
                        race(
                                () -> publish(p),
                                200,
                                () ->
                                        response(
                                                p.fixture().admin(),
                                                "POST",
                                                importPath(job) + "/apply",
                                                Map.of())))
                .isEqualTo(404);
        assertActive(p);
        var pending = call(p.fixture().admin(), "GET", importPath(job), null, 200);
        assertThat(pending.get("status").asText()).isEqualTo("VALIDATED");
        assertThat(pending.get("committedItems").asInt()).isZero();
        call(p.fixture().admin(), "POST", importPath(job) + "/cancel", Map.of(), 200);
    }

    @Test
    void claimInFlightStillBlocksPublicationOfQueuedImport() throws Exception {
        var p = initial("畉");
        String admin = p.fixture().admin();
        String job = validatedImport(admin, p.draft());
        call(admin, "POST", importPath(job) + "/apply", Map.of(), 202);
        jdbc.execute(
                """
CREATE FUNCTION qa05_claim_gate() RETURNS trigger LANGUAGE plpgsql AS $gate$
BEGIN
    IF NEW.id=TG_ARGV[0]::uuid AND NEW.status='PROCESSING' THEN
        PERFORM pg_advisory_xact_lock(805004);
    END IF;
    RETURN NEW;
END;
$gate$
""");
        jdbc.execute(
                "CREATE TRIGGER qa05_claim_gate BEFORE UPDATE ON content_import_jobs FOR EACH ROW "
                        + "EXECUTE FUNCTION qa05_claim_gate('"
                        + job
                        + "')");
        try (Connection gate = dataSource.getConnection();
                var pool = Executors.newFixedThreadPool(2)) {
            gate.setAutoCommit(false);
            int gatePid;
            try (var statement = gate.createStatement();
                    var rows =
                            statement.executeQuery(
                                    "SELECT pg_backend_pid(), pg_advisory_xact_lock(805004)")) {
                rows.next();
                gatePid = rows.getInt(1);
            }
            try {
                var claiming = pool.submit(() -> importExecution.claim().orElseThrow());
                int claimPid = waitForBlockedSession(gatePid, claiming);
                System.out.printf("R05 claim evidence: worker=%d advisory=%d%n", claimPid, gatePid);
                // Claim holds only the job lock. Publication must observe committed QUEUED state
                // and reject without waiting for the claim transaction to finish.
                var publishing = pool.submit(() -> publish(p));
                assertThat(publishing.get(15, TimeUnit.SECONDS)).isEqualTo(409);
                assertThat(claiming.isDone()).isFalse();
                assertUnpublished(p);
                gate.commit();
                var claim = claiming.get(30, TimeUnit.SECONDS);
                assertThat(claim.jobId()).isEqualTo(UUID.fromString(job));
                assertThat(call(admin, "GET", importPath(job), null, 200).get("status").asText())
                        .isEqualTo("PROCESSING");
                importExecution.fail(claim, "R05_CLAIM_TEST_CLEANUP");
            } finally {
                gate.rollback();
                pool.shutdownNow();
            }
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS qa05_claim_gate ON content_import_jobs");
            jdbc.execute("DROP FUNCTION IF EXISTS qa05_claim_gate()");
        }
    }

    @Test
    void independentLevelsPublishBeforeOtherTransactionCommits() throws Exception {
        var first = initial("畊");
        String curriculum =
                jdbc.queryForObject(
                                "SELECT curriculum_id FROM levels WHERE id=?",
                                UUID.class,
                                UUID.fromString(first.fixture().levelId()))
                        .toString();
        var other = createFixture("畋", curriculum, null);
        var second = prepare(other, other.firstDraft(), null);
        var held = new CompletableFuture<Integer>();
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var publishing =
                    pool.submit(
                            () -> {
                                try {
                                    return new TransactionTemplate(transactions)
                                            .execute(
                                                    tx -> {
                                                        int result = invoke(() -> publish(first));
                                                        assertThat(result).isEqualTo(200);
                                                        held.complete(pid());
                                                        try {
                                                            assertThat(
                                                                            release.await(
                                                                                    30,
                                                                                    TimeUnit
                                                                                            .SECONDS))
                                                                    .isTrue();
                                                        } catch (InterruptedException e) {
                                                            Thread.currentThread().interrupt();
                                                            throw new IllegalStateException(e);
                                                        }
                                                        return result;
                                                    });
                                } catch (RuntimeException | Error e) {
                                    held.completeExceptionally(e);
                                    throw e;
                                }
                            });
            try {
                int firstPid = held.get(30, TimeUnit.SECONDS);
                var independent = pool.submit(() -> publish(second));
                assertThat(independent.get(15, TimeUnit.SECONDS)).isEqualTo(200);
                assertThat(publishing.isDone()).isFalse();
                assertActive(second);
                System.out.printf(
                        "R05 independent level committed while PID %d still held locks%n",
                        firstPid);
                release.countDown();
                assertThat(publishing.get(30, TimeUnit.SECONDS)).isEqualTo(200);
                assertActive(first);
            } finally {
                release.countDown();
                pool.shutdownNow();
            }
        }
    }

    @Test
    void workerReallyExecutesAndCommitsVocabularyWhilePublishWaits() throws Exception {
        var p = initial("畄");
        String admin = p.fixture().admin();
        String job = validatedImport(admin, p.draft());
        call(admin, "POST", importPath(job) + "/apply", Map.of(), 202);
        var claim = importExecution.claim().orElseThrow();
        assertThat(claim.jobId()).isEqualTo(UUID.fromString(job));
        // Pause inside execute AFTER vocabulary creation, BEFORE the job completion commits.
        jdbc.execute(
                """
CREATE FUNCTION qa05_worker_gate() RETURNS trigger LANGUAGE plpgsql AS $gate$
BEGIN
    IF NEW.id=TG_ARGV[0]::uuid AND NEW.status='COMPLETED' THEN
        PERFORM pg_advisory_xact_lock(805003);
    END IF;
    RETURN NEW;
END;
$gate$
""");
        jdbc.execute(
                "CREATE TRIGGER qa05_worker_gate BEFORE UPDATE ON content_import_jobs FOR EACH ROW "
                        + "EXECUTE FUNCTION qa05_worker_gate('"
                        + job
                        + "')");
        try (Connection gate = dataSource.getConnection();
                var pool = Executors.newFixedThreadPool(2)) {
            gate.setAutoCommit(false);
            int gatePid;
            try (var statement = gate.createStatement()) {
                try (var rows =
                        statement.executeQuery(
                                "SELECT pg_backend_pid(), pg_advisory_xact_lock(805003)")) {
                    rows.next();
                    gatePid = rows.getInt(1);
                }
            }
            try {
                var worker = pool.submit(() -> importExecution.execute(claim));
                int workerPid = waitForBlockedSession(gatePid, worker);
                var publishing = pool.submit(() -> publish(p));
                int publishPid = waitForBlockedSession(workerPid, publishing);
                assertThat(publishPid).isNotEqualTo(workerPid);
                System.out.printf(
                        "R05 worker evidence: publish=%d worker=%d advisory=%d%n",
                        publishPid, workerPid, gatePid);
                assertThat(
                                count(
                                        "SELECT count(*) FROM release_words WHERE release_id=?",
                                        p.draft()))
                        .isEqualTo(1);
                gate.commit();
                worker.get(30, TimeUnit.SECONDS);
                assertThat(publishing.get(30, TimeUnit.SECONDS)).isEqualTo(409);
            } finally {
                gate.rollback();
                pool.shutdownNow();
            }
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS qa05_worker_gate ON content_import_jobs");
            jdbc.execute("DROP FUNCTION IF EXISTS qa05_worker_gate()");
        }
        var done = call(admin, "GET", importPath(job), null, 200);
        assertThat(done.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(done.get("committedItems").asInt()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM release_words WHERE release_id=?", p.draft()))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                """
SELECT count(*) FROM release_words w JOIN word_revisions r USING(word_id,revision_no)
WHERE w.release_id=? AND r.hanzi='龧'
""",
                                Long.class,
                                UUID.fromString(p.draft())))
                .isEqualTo(1);
        assertUnpublished(p);
    }

    @Test
    void auditFailureAfterActivationRollsBackEntirePublication() throws Exception {
        var first = initial("畆");
        assertThat(publish(first)).isEqualTo(200);
        var second = replacement(first, "release-2");
        installAuditFault(second, false);
        try {
            assertThatThrownBy(() -> publish(second)).hasStackTraceContaining("R05_AUDIT_FAILURE");
            assertActive(first);
            assertUnpublished(second);
        } finally {
            removeAuditFault();
        }
        assertThat(publish(second)).isEqualTo(200);
        assertActive(second);
    }

    @Test
    void databaseStatementTimeoutAtAuditRollsBackEntirePublication() throws Exception {
        var first = initial("畇");
        assertThat(publish(first)).isEqualTo(200);
        var second = replacement(first, "release-2");
        installAuditFault(second, true);
        try {
            assertThatThrownBy(
                            () ->
                                    new TransactionTemplate(transactions)
                                            .execute(
                                                    tx -> {
                                                        jdbc.execute(
                                                                "SET LOCAL"
                                                                    + " statement_timeout='1000ms'");
                                                        return invoke(() -> publish(second));
                                                    }))
                    .hasStackTraceContaining("canceling statement due to statement timeout");
            assertActive(first);
            assertUnpublished(second);
        } finally {
            removeAuditFault();
        }
        assertThat(publish(second)).isEqualTo(200);
        assertActive(second);
    }

    @Test
    void partialProjectionFailureRollsBackSealKeysAndActiveSwitch() throws Exception {
        projectionFailure(false, "畈");
    }

    @Test
    void projectionStatementTimeoutRollsBackSealKeysAndActiveSwitch() throws Exception {
        projectionFailure(true, "畉");
    }

    private void projectionFailure(boolean timeout, String hanzi) throws Exception {
        var first = initial(hanzi);
        assertThat(publish(first)).isEqualTo(200);
        var second = replacement(first, "release-2");
        String fault =
                timeout ? "PERFORM pg_sleep(3);" : "RAISE EXCEPTION 'R0704_PROJECTION_FAILURE';";
        jdbc.execute(
                """
CREATE FUNCTION qa0704_projection_fault() RETURNS trigger LANGUAGE plpgsql AS $gate$
BEGIN
    IF NEW.release_id=TG_ARGV[0]::uuid AND NEW.entity_type='CHARACTER' THEN
        IF NOT EXISTS(SELECT 1 FROM dictionary_search_keys WHERE release_id=NEW.release_id AND entity_type='WORD')
            OR NOT EXISTS(SELECT 1 FROM catalog_release_seals WHERE release_id=NEW.release_id)
            OR NOT EXISTS(SELECT 1 FROM catalog_releases WHERE id=TG_ARGV[1]::uuid AND status='PUBLISHED')
        THEN RAISE EXCEPTION 'R0704_PARTIAL_BUILD_NOT_REACHED'; END IF;
        %s
    END IF;
    RETURN NEW;
END;
$gate$
"""
                        .formatted(fault));
        jdbc.execute(
                "CREATE TRIGGER qa0704_projection_fault BEFORE INSERT ON dictionary_search_keys "
                        + "FOR EACH ROW EXECUTE FUNCTION qa0704_projection_fault('"
                        + second.draft()
                        + "','"
                        + first.draft()
                        + "')");
        try {
            if (timeout) {
                assertThatThrownBy(
                                () ->
                                        new TransactionTemplate(transactions)
                                                .execute(
                                                        tx -> {
                                                            jdbc.execute(
                                                                    "SET LOCAL"
                                                                        + " statement_timeout='1500ms'");
                                                            return invoke(() -> publish(second));
                                                        }))
                        .hasStackTraceContaining("canceling statement due to statement timeout");
            } else {
                assertThatThrownBy(() -> publish(second))
                        .hasStackTraceContaining("R0704_PROJECTION_FAILURE");
            }
            assertActive(first);
            assertUnpublished(second);
            assertThat(
                            count(
                                    "SELECT count(*) FROM published_topic_snapshots WHERE"
                                            + " release_id=?",
                                    second.draft()))
                    .isZero();
            assertThat(
                            count(
                                    "SELECT count(*) FROM release_character_revisions WHERE"
                                            + " release_id=?",
                                    second.draft()))
                    .isZero();
        } finally {
            jdbc.execute(
                    "DROP TRIGGER IF EXISTS qa0704_projection_fault ON dictionary_search_keys");
            jdbc.execute("DROP FUNCTION IF EXISTS qa0704_projection_fault()");
        }
        assertThat(publish(second)).isEqualTo(200);
        assertActive(second);
    }

    private void installAuditFault(Prepared target, boolean timeout) {
        String fault = timeout ? "PERFORM pg_sleep(3);" : "RAISE EXCEPTION 'R05_AUDIT_FAILURE';";
        jdbc.execute(
                """
CREATE FUNCTION qa05_audit_fault() RETURNS trigger LANGUAGE plpgsql AS $gate$
BEGIN
    IF NEW.action='RELEASE_PUBLISHED' AND NEW.entity_id=TG_ARGV[0]::uuid THEN
        IF NOT EXISTS (SELECT 1 FROM catalog_releases WHERE id=NEW.entity_id AND status='PUBLISHED')
            OR NOT EXISTS (SELECT 1 FROM catalog_releases WHERE id=TG_ARGV[1]::uuid AND status='RETIRED')
        THEN RAISE EXCEPTION 'R05_ACTIVATION_NOT_REACHED'; END IF;
        %s
    END IF;
    RETURN NEW;
END;
$gate$
"""
                        .formatted(fault));
        jdbc.execute(
                "CREATE TRIGGER qa05_audit_fault BEFORE INSERT ON content_audit_logs FOR EACH ROW "
                        + "EXECUTE FUNCTION qa05_audit_fault('"
                        + target.draft()
                        + "','"
                        + target.active()
                        + "')");
    }

    private void removeAuditFault() {
        jdbc.execute("DROP TRIGGER IF EXISTS qa05_audit_fault ON content_audit_logs");
        jdbc.execute("DROP FUNCTION IF EXISTS qa05_audit_fault()");
    }

    @AfterAll
    static void cleanup() throws IOException {
        cleanupRoot(ROOT);
    }
}
