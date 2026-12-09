package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.laoban.ingestion.application.port.in.ImportExecutionService;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Testcontainers
@SpringBootTest(
        properties = {
            "identity.enabled=true",
            "media.storage.enabled=true",
            "offline.package.enabled=true",
            "identity.otp-secret=synthetic-test-key-not-for-production-123",
            "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"
        })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ManagedReleasePublicationApiTest extends MediaApiTestSupport {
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

    @Test
    void publicationExposesOnlyEligibleCatalogAndMedia() throws Exception {
        assertPublishedCatalogAndMedia(createFixture("龦"));
    }

    @Test
    void replacementRollbackAndRevocationPreserveReleaseHistory() throws Exception {
        Fixture fixture = createFixture("龥");
        publishFixture(
                fixture.admin(), fixture.user(), fixture.levelPath(), fixture.firstDraft(), null);
        String etag =
                mvc.perform(get(fixture.mediaPath()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getHeader("ETag");
        assertThat(etag).isNotBlank();
        String secondDraft = replaceAndRollback(fixture);
        assertRevokedRightsFailClosed(fixture, secondDraft, etag);
    }

    @Test
    void offlinePackageRequiresSeparateRightsAndRecoversWithoutStaleDownloads() throws Exception {
        Fixture fixture = createFixture("龨");
        String admin = fixture.admin(), user = fixture.user(), release = fixture.firstDraft();
        publishFixture(admin, user, fixture.levelPath(), release, null);
        String build = "/api/v1/admin/releases/" + release + "/offline-package";
        String current = "/api/v1/offline/levels/" + fixture.levelId() + "/package";
        call(user, "POST", build, null, 403);
        call(admin, "POST", build, null, 404);
        var state = call(admin, "GET", "/api/v1/admin/releases/" + release, null, 200);
        var text = new java.util.HashMap<String, Object>();
        text.put("contentDigest", state.path("contentDigest").asText());
        text.put("expectedDraftVersion", null);
        text.put("expectedDecisionId", state.path("textRightsDecisionId").asText());
        text.put("status", "CLEARED");
        text.put("offlineAllowed", true);
        text.put("evidenceReference", "Synthetic offline fixture only");
        text.put("reason", "Test offline rights");
        var textDecision =
                call(
                        admin,
                        "POST",
                        "/api/v1/admin/releases/" + release + "/text-rights",
                        text,
                        201);
        call(admin, "POST", build, null, 404);
        var incomplete = new java.util.HashMap<String, Object>();
        incomplete.put(
                "expectedAssetRowVersion",
                jdbc.queryForObject(
                        "SELECT row_version FROM media_assets WHERE id=?",
                        Long.class,
                        fixture.audio()));
        incomplete.put("allowed", true);
        incomplete.put("evidenceReference", "Synthetic offline fixture only");
        call(
                admin,
                "POST",
                "/api/v1/admin/media/" + fixture.audio() + "/offline-rights",
                incomplete,
                400);
        var audio = offlineDecision(fixture, fixture.audio(), null, true, 201);
        call(admin, "POST", build, null, 404);
        offlineDecision(fixture, fixture.stroke(), null, true, 201);
        var rightsPath = "/api/v1/admin/media/" + fixture.audio() + "/offline-rights";
        call(user, "GET", rightsPath, null, 403);
        assertThat(call(admin, "GET", rightsPath, null, 200).path("eligible").asBoolean()).isTrue();
        Path stored =
                ROOT.resolve(
                        new StorageKey(MediaFormat.MP3, sha(fixture.audioBytes())).relativePath());
        Path backup = Files.createTempFile(ROOT, "qa08b-audio-", ".bak");
        Files.move(stored, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try {
            call(admin, "POST", build, null, 503);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM offline_content_packages WHERE"
                                            + " release_id=?",
                                    Long.class,
                                    UUID.fromString(release)))
                    .isZero();
        } finally {
            Files.move(backup, stored, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        var metadata = call(admin, "POST", build, null, 200);
        var again = call(admin, "POST", build, null, 200);
        assertThat(again.path("packageId")).isEqualTo(metadata.path("packageId"));
        assertThat(call(user, "GET", current, null, 200).path("packageId"))
                .isEqualTo(metadata.path("packageId"));
        String download = metadata.path("downloadPath").asText();
        mvc.perform(get(download)).andExpect(status().isUnauthorized());
        var response =
                mvc.perform(get(download).header("Authorization", "Bearer " + user))
                        .andExpect(status().isOk())
                        .andExpect(content().contentType("application/zip"))
                        .andReturn()
                        .getResponse();
        byte[] bytes = response.getContentAsByteArray();
        assertThat(bytes.length).isEqualTo(metadata.path("sizeBytes").asInt());
        assertThat(hash(bytes)).isEqualTo(metadata.path("archiveSha256").asText());
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        Path evidence = Path.of("target", "offline-evidence");
        Files.createDirectories(evidence);
        Files.write(evidence.resolve("synthetic-package.zip"), bytes);
        Files.writeString(evidence.resolve("sha256.txt"), metadata.path("archiveSha256").asText());
        var entries = new java.util.TreeMap<String, byte[]>();
        try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                assertThat(entries.put(entry.getName(), zip.readAllBytes())).isNull();
            }
        }
        var manifest = json.readTree(entries.remove("manifest.json"));
        assertThat(manifest).isEqualTo(metadata.path("manifest"));
        assertThat(manifest.path("counts").path("links").asInt()).isEqualTo(2);
        assertThat(json.readTree(entries.get("words.json")).size()).isEqualTo(1);
        assertThat(json.readTree(entries.get("characters.json")).size()).isEqualTo(1);
        assertThat(json.readTree(entries.get("links.json")).size()).isEqualTo(2);
        assertThat(entries).hasSize(7);
        for (var entry : manifest.path("entries")) {
            byte[] file = entries.get(entry.path("path").asText());
            assertThat(file).isNotNull();
            assertThat(file.length).isEqualTo(entry.path("sizeBytes").asInt());
            assertThat(hash(file)).isEqualTo(entry.path("sha256").asText());
        }
        assertThat(entries.get("media/" + hash(fixture.audioBytes()) + ".mp3"))
                .isEqualTo(fixture.audioBytes());
        assertThat(entries.get("media/" + hash(fixture.strokeBytes()) + ".json"))
                .isEqualTo(fixture.strokeBytes());
        var revoked =
                offlineDecision(
                        fixture, fixture.audio(), audio.path("decisionId").asText(), false, 201);
        call(user, "GET", current, null, 404);
        mvc.perform(
                        get(download)
                                .header("Authorization", "Bearer " + user)
                                .header("If-None-Match", "*"))
                .andExpect(status().isNotFound());
        offlineDecision(fixture, fixture.audio(), audio.path("decisionId").asText(), true, 409);
        offlineDecision(fixture, fixture.audio(), revoked.path("decisionId").asText(), true, 201);
        var recovered = call(admin, "POST", build, null, 200);
        assertThat(recovered.path("packageId")).isNotEqualTo(metadata.path("packageId"));
        // Simulate DBA-level corruption only in this disposable test database.
        UUID damaged = UUID.fromString(recovered.path("packageId").asText());
        jdbc.execute(
                "ALTER TABLE offline_content_packages DISABLE TRIGGER"
                        + " offline_content_package_immutable");
        try {
            assertThat(
                            jdbc.update(
                                    "UPDATE offline_content_packages SET"
                                            + " archive=set_byte(archive,0,0) WHERE id=?",
                                    damaged))
                    .isEqualTo(1);
        } finally {
            jdbc.execute(
                    "ALTER TABLE offline_content_packages ENABLE TRIGGER"
                            + " offline_content_package_immutable");
        }
        mvc.perform(
                        get(recovered.path("downloadPath").asText())
                                .header("Authorization", "Bearer " + user))
                .andExpect(status().isServiceUnavailable());
        var repaired = call(admin, "POST", build, null, 200);
        assertThat(repaired.path("packageId")).isNotEqualTo(recovered.path("packageId"));
        mvc.perform(
                        get(recovered.path("downloadPath").asText())
                                .header("Authorization", "Bearer " + user))
                .andExpect(status().isNotFound());
        mvc.perform(
                        get(repaired.path("downloadPath").asText())
                                .header("Authorization", "Bearer " + user))
                .andExpect(status().isOk());
        mvc.perform(get(download).header("Authorization", "Bearer " + user))
                .andExpect(status().isNotFound());
        text.put("expectedDecisionId", textDecision.path("id").asText());
        text.put("offlineAllowed", false);
        call(admin, "POST", "/api/v1/admin/releases/" + release + "/text-rights", text, 201);
        call(user, "GET", current, null, 404);
        mvc.perform(
                        get(repaired.path("downloadPath").asText())
                                .header("Authorization", "Bearer " + user))
                .andExpect(status().isNotFound());
    }

    private JsonNode offlineDecision(
            Fixture f, UUID asset, String expected, boolean allowed, int status) throws Exception {
        var body = new java.util.HashMap<String, Object>();
        body.put(
                "expectedAssetRowVersion",
                jdbc.queryForObject(
                        "SELECT row_version FROM media_assets WHERE id=?", Long.class, asset));
        body.put("expectedDecisionId", expected);
        body.put("allowed", allowed);
        body.put("evidenceReference", "Synthetic offline fixture only");
        return call(
                f.admin(),
                "POST",
                "/api/v1/admin/media/" + asset + "/offline-rights",
                body,
                status);
    }

    private static String hash(byte[] bytes) throws Exception {
        return java.util.HexFormat.of()
                .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private Fixture createFixture(String hanzi) throws Exception {
        String admin = token("ADMIN");
        String user = token("USER");
        String prefix = "/api/v1/admin";
        byte[] audioBytes = frames();
        byte[] strokeBytes =
                "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID audio = uploadFixture(admin, audioBytes, "MP3", "NATIVE", "release-audio-" + hanzi);
        UUID stroke =
                uploadFixture(
                        admin,
                        strokeBytes,
                        "HANZI_WRITER_JSON",
                        "MANUAL",
                        "release-stroke-" + hanzi,
                        hanzi);
        approve(admin, audio);
        approve(admin, stroke);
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
        var level =
                call(
                        admin,
                        "POST",
                        prefix + "/levels",
                        Map.of(
                                "curriculumId",
                                curriculum.get("id").asText(),
                                "code",
                                "HSK1",
                                "name",
                                "Original level",
                                "sortOrder",
                                1,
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

    private void assertPublishedCatalogAndMedia(Fixture fixture) throws Exception {
        String admin = fixture.admin();
        String user = fixture.user();
        String levelId = fixture.levelId();
        String levelPath = fixture.levelPath();
        String firstDraft = fixture.firstDraft();
        String topicId = fixture.topicId();
        String wordId = fixture.wordId();
        String charId = fixture.charId();
        UUID audio = fixture.audio();
        UUID stroke = fixture.stroke();
        byte[] audioBytes = fixture.audioBytes();
        byte[] strokeBytes = fixture.strokeBytes();
        String mediaPath = "/api/v1/media/" + audio + "/content";
        mvc.perform(get(mediaPath)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/characters/" + charId)).andExpect(status().isNotFound());
        var first = publishFixture(admin, user, levelPath, firstDraft, null);
        assertThat(first.get("release").get("id").asText()).isEqualTo(firstDraft);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT word_count FROM dictionary_search_projections WHERE"
                                        + " release_id=?",
                                Long.class,
                                UUID.fromString(firstDraft)))
                .isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT character_count FROM dictionary_search_projections WHERE"
                                        + " release_id=?",
                                Long.class,
                                UUID.fromString(firstDraft)))
                .isEqualTo(1L);
        mvc.perform(get("/api/v1/levels/" + levelId + "/release"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.links").value(2));
        mvc.perform(get("/api/v1/topics").param("levelId", levelId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Frozen topic"));
        mvc.perform(get("/api/v1/words/" + wordId).param("releaseId", firstDraft))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.characters.length()").value(2))
                .andExpect(jsonPath("$.audio[0].assetId").value(audio.toString()));
        mvc.perform(get("/api/v1/characters/" + charId).param("releaseId", firstDraft))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strokeData[0].assetId").value(stroke.toString()));
        mvc.perform(get("/api/v1/characters/" + charId + "/words").param("releaseId", firstDraft))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].occurrences.length()").value(2));
        mvc.perform(
                        get("/api/v1/characters")
                                .param("releaseId", firstDraft)
                                .param("levelId", levelId)
                                .param("topicId", topicId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(charId));
        mvc.perform(
                        get("/api/v1/characters/" + charId + "/words")
                                .param("releaseId", firstDraft)
                                .param("topicId", topicId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(
                        get("/api/v1/search")
                                .param("keyword", "chang2chang2")
                                .param("releaseId", firstDraft))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(wordId));
        String etag =
                mvc.perform(get(mediaPath))
                        .andExpect(status().isOk())
                        .andExpect(content().bytes(audioBytes))
                        .andExpect(content().contentType("audio/mpeg"))
                        .andReturn()
                        .getResponse()
                        .getHeader("ETag");
        mvc.perform(get(mediaPath).header("If-None-Match", etag))
                .andExpect(status().isNotModified());
        assertUnavailableMediaDoesNotReturn304(mediaPath, etag, wordId, audioBytes);
        assertPublishedSnapshotImmutable(firstDraft);
        assertInvalidDictionaryRequests(firstDraft);
        mvc.perform(get("/api/v1/media/" + stroke + "/content"))
                .andExpect(status().isOk())
                .andExpect(content().bytes(strokeBytes));
    }

    private String replaceAndRollback(Fixture fixture) throws Exception {
        String admin = fixture.admin();
        String user = fixture.user();
        String levelPath = fixture.levelPath();
        String levelId = fixture.levelId();
        String firstDraft = fixture.firstDraft();
        String wordId = fixture.wordId();
        var next = call(admin, "POST", levelPath + "/drafts", Map.of("version", "release-2"), 201);
        String secondDraft = next.get("draftId").asText();
        assertThat(next.get("name").asText()).isEqualTo("Original level");
        assertThat(next.get("targetVocabularyCount").asInt()).isEqualTo(1);
        call(
                admin,
                "PATCH",
                levelPath,
                Map.of(
                        "draftId",
                        secondDraft,
                        "rowVersion",
                        next.get("rowVersion").asLong(),
                        "name",
                        "Second level",
                        "sortOrder",
                        1,
                        "targetVocabularyCount",
                        1),
                200);
        mvc.perform(get("/api/v1/levels/" + levelId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Original level"));
        publishFixture(admin, user, levelPath, secondDraft, firstDraft);
        mvc.perform(get("/api/v1/levels/" + levelId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Second level"));
        mvc.perform(get("/api/v1/words/" + wordId).param("releaseId", firstDraft))
                .andExpect(status().isNotFound());
        // A future metadata edit must not invalidate the historical release digest.
        assertThat(
                        jdbc.update(
                                "UPDATE levels SET code=? WHERE id=?",
                                "ROLLBACK_" + UUID.randomUUID().toString().substring(0, 8),
                                UUID.fromString(levelId)))
                .isEqualTo(1);
        call(
                admin,
                "POST",
                levelPath + "/rollback",
                Map.of(
                        "targetReleaseId",
                        firstDraft,
                        "expectedActiveReleaseId",
                        secondDraft,
                        "reason",
                        "Fixture rollback"),
                200);
        mvc.perform(get("/api/v1/levels/" + levelId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Original level"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM catalog_releases WHERE level_id=? AND"
                                        + " status='PUBLISHED'",
                                Integer.class,
                                UUID.fromString(levelId)))
                .isEqualTo(1);
        return secondDraft;
    }

    private void assertRevokedRightsFailClosed(Fixture fixture, String secondDraft, String etag)
            throws Exception {
        String admin = fixture.admin();
        String prefix = "/api/v1/admin";
        String levelPath = fixture.levelPath();
        String firstDraft = fixture.firstDraft();
        String wordId = fixture.wordId();
        String charId = fixture.charId();
        UUID audio = fixture.audio();
        UUID stroke = fixture.stroke();
        String mediaPath = fixture.mediaPath();
        call(
                admin,
                "POST",
                prefix + "/media/" + audio + "/rights",
                Map.of(
                        "decision",
                        "RESTRICTED",
                        "reason",
                        "Fixture revoke",
                        "expectedRowVersion",
                        3),
                200);
        mvc.perform(get(mediaPath).header("If-None-Match", etag)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/words/" + wordId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.audio.length()").value(0));
        call(
                admin,
                "POST",
                levelPath + "/rollback",
                Map.of(
                        "targetReleaseId",
                        secondDraft,
                        "expectedActiveReleaseId",
                        firstDraft,
                        "reason",
                        "Ineligible rollback"),
                422);
        var current = call(admin, "GET", prefix + "/releases/" + firstDraft, null, 200);
        var revoke = new java.util.HashMap<String, Object>();
        revoke.put("contentDigest", current.get("contentDigest").asText());
        revoke.put("expectedDraftVersion", null);
        revoke.put("expectedDecisionId", current.get("textRightsDecisionId").asText());
        revoke.put("status", "RESTRICTED");
        revoke.put("offlineAllowed", false);
        revoke.put("evidenceReference", "Synthetic revocation");
        revoke.put("reason", "Fixture");
        call(admin, "POST", prefix + "/releases/" + firstDraft + "/text-rights", revoke, 201);
        mvc.perform(get("/api/v1/words/" + wordId)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/characters/" + charId)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/media/" + stroke + "/content")).andExpect(status().isNotFound());
    }

    private void assertUnavailableMediaDoesNotReturn304(
            String mediaPath, String etag, String wordId, byte[] audioBytes) throws Exception {
        Path stored = ROOT.resolve(new StorageKey(MediaFormat.MP3, sha(audioBytes)).relativePath());
        Path backup = Files.createTempFile(ROOT, "qa08-media-", ".bak");
        Files.move(stored, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try {
            mvc.perform(get(mediaPath)).andExpect(status().isServiceUnavailable());
            mvc.perform(get(mediaPath).header("If-None-Match", etag))
                    .andExpect(status().isServiceUnavailable());
            mvc.perform(get("/api/v1/words/" + wordId)).andExpect(status().isOk());
        } finally {
            Files.move(backup, stored, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        mvc.perform(get(mediaPath))
                .andExpect(status().isOk())
                .andExpect(content().bytes(audioBytes));
        mvc.perform(
                        get("/api/v1/media/" + UUID.randomUUID() + "/content")
                                .header("If-None-Match", etag))
                .andExpect(status().isNotFound());
    }

    private void assertPublishedSnapshotImmutable(String draft) {
        UUID id = UUID.fromString(draft);
        for (String table :
                java.util.List.of(
                        "release_words",
                        "published_level_snapshots",
                        "published_topic_snapshots",
                        "release_character_revisions",
                        "catalog_release_seals",
                        "content_level_drafts")) {
            assertThatThrownBy(
                            () -> jdbc.update("DELETE FROM " + table + " WHERE release_id=?", id))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM " + table + " WHERE release_id=?",
                                    Integer.class,
                                    id))
                    .isPositive();
        }
    }

    private void assertInvalidDictionaryRequests(String release) throws Exception {
        mvc.perform(get("/api/v1/search").param("keyword", "").param("releaseId", release))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/search").param("keyword", "chang").param("type", "INVALID"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/search").param("keyword", "chang").param("size", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/characters").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/characters").param("releaseId", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        get("/api/v1/search")
                                .param("keyword", "chang")
                                .param("levelId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    private JsonNode publishFixture(
            String admin, String user, String levelPath, String draft, String active)
            throws Exception {
        var release = call(admin, "GET", "/api/v1/admin/releases/" + draft, null, 200);
        if (release.get("version").asText().startsWith("draft-")) {
            var label =
                    Map.of(
                            "expectedDraftVersion",
                            release.get("draftVersion").asLong(),
                            "version",
                            "release-1",
                            "reason",
                            "Fixture version");
            call(user, "PATCH", "/api/v1/admin/releases/" + draft + "/version", label, 403);
            call(admin, "PATCH", "/api/v1/admin/releases/" + draft + "/version", label, 200);
            call(admin, "PATCH", "/api/v1/admin/releases/" + draft + "/version", label, 409);
        }
        var validation = new java.util.HashMap<String, Object>();
        validation.put("draftId", draft);
        validation.put(
                "expectedDraftVersion",
                call(admin, "GET", levelPath, null, 200).get("rowVersion").asLong());
        validation.put("expectedActiveReleaseId", active);
        var report = call(admin, "POST", levelPath + "/publish-validation", validation, 200);
        assertThat(report.get("valid").asBoolean()).isFalse();
        var rights = new java.util.HashMap<String, Object>();
        rights.put("contentDigest", report.get("contentDigest").asText());
        rights.put("expectedDraftVersion", validation.get("expectedDraftVersion"));
        rights.put("expectedDecisionId", null);
        rights.put("status", "CLEARED");
        rights.put("offlineAllowed", false);
        rights.put("evidenceReference", "Synthetic fixture only");
        rights.put("reason", "Test");
        var decision =
                call(
                        admin,
                        "POST",
                        "/api/v1/admin/releases/" + draft + "/text-rights",
                        rights,
                        201);
        var recovered = call(admin, "GET", "/api/v1/admin/releases/" + draft, null, 200);
        assertThat(recovered.get("textRightsDecisionId").asText())
                .isEqualTo(decision.get("id").asText());
        assertThat(recovered.get("textRightsStatus").asText()).isEqualTo("CLEARED");
        var approved = call(admin, "POST", levelPath + "/publish-validation", validation, 200);
        assertThat(approved.get("valid").asBoolean()).isTrue();
        var publish = new java.util.HashMap<>(validation);
        publish.put("reason", "Fixture publish");
        publish.put("validationDigest", report.get("validationDigest").asText());
        call(admin, "POST", levelPath + "/publish", publish, 409);
        publish.put("validationDigest", approved.get("validationDigest").asText());
        call(user, "POST", levelPath + "/publish", publish, 403);
        if (active != null) {
            assertFailedActivationRollsBack(admin, levelPath, draft, active, publish);
            assertActiveImportBlocksPublication(admin, levelPath, draft, validation, publish);
            var race = raceImportApplyAndPublish(admin, token("ADMIN"), levelPath, draft, publish);
            if (race != null) return race;
        }
        return publishConcurrently(admin, token("ADMIN"), levelPath, draft, publish);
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

    private void assertActiveImportBlocksPublication(
            String admin,
            String levelPath,
            String draft,
            Map<String, Object> validation,
            Map<String, Object> publish)
            throws Exception {
        String job = validatedImport(admin, draft);
        var queued = call(admin, "POST", importPath(job) + "/apply", Map.of(), 202);
        assertThat(queued.get("status").asText()).isEqualTo("QUEUED");
        assertImportPublicationBlocked(admin, levelPath, validation, publish);
        var claim = importExecution.claim().orElseThrow();
        assertThat(claim.jobId()).isEqualTo(UUID.fromString(job));
        try {
            var processing = call(admin, "GET", importPath(job), null, 200);
            assertThat(processing.get("status").asText()).isEqualTo("PROCESSING");
            assertImportPublicationBlocked(admin, levelPath, validation, publish);
        } finally {
            importExecution.fail(claim, "QA08_SYNTHETIC_CLAIM");
        }
        var failed = call(admin, "GET", importPath(job), null, 200);
        assertThat(failed.get("status").asText()).isEqualTo("FAILED");
        assertThat(failed.get("committedItems").asInt()).isZero();
        var restored = call(admin, "POST", levelPath + "/publish-validation", validation, 200);
        assertThat(restored.get("valid").asBoolean()).isTrue();
        assertThat(restored.get("validationDigest").asText())
                .isEqualTo(publish.get("validationDigest"));
    }

    private void assertImportPublicationBlocked(
            String admin,
            String levelPath,
            Map<String, Object> validation,
            Map<String, Object> publish)
            throws Exception {
        var blocked = call(admin, "POST", levelPath + "/publish-validation", validation, 200);
        assertThat(blocked.get("valid").asBoolean()).isFalse();
        assertThat(blocked.get("issues").toString()).contains("IMPORT_ACTIVE");
        call(admin, "POST", levelPath + "/publish", publish, 409);
        var current = new java.util.HashMap<>(publish);
        current.put("validationDigest", blocked.get("validationDigest").asText());
        call(admin, "POST", levelPath + "/publish", current, 422);
        assertThat(releaseStatus(UUID.fromString((String) publish.get("draftId"))))
                .isEqualTo("DRAFT");
    }

    private JsonNode raceImportApplyAndPublish(
            String admin, String other, String levelPath, String draft, Map<String, Object> body)
            throws Exception {
        String job = validatedImport(admin, draft);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var publishing =
                    pool.submit(
                            () ->
                                    postAfterBarrier(
                                            admin, levelPath + "/publish", body, ready, start));
            var applying =
                    pool.submit(
                            () ->
                                    postAfterBarrier(
                                            other,
                                            importPath(job) + "/apply",
                                            Map.of(),
                                            ready,
                                            start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var publication = publishing.get(130, TimeUnit.SECONDS);
            var application = applying.get(130, TimeUnit.SECONDS);
            var persisted = call(admin, "GET", importPath(job), null, 200);
            assertThat(persisted.get("committedItems").asInt()).isZero();
            if (application.getStatus() == 202) {
                assertThat(publication.getStatus()).isEqualTo(409);
                assertThat(persisted.get("status").asText()).isEqualTo("QUEUED");
                assertThat(releaseStatus(UUID.fromString(draft))).isEqualTo("DRAFT");
                call(admin, "POST", importPath(job) + "/cancel", Map.of(), 200);
                return null;
            }
            assertThat(application.getStatus()).isEqualTo(404);
            assertThat(publication.getStatus()).isEqualTo(200);
            assertThat(persisted.get("status").asText()).isEqualTo("VALIDATED");
            assertThat(releaseStatus(UUID.fromString(draft))).isEqualTo("PUBLISHED");
            assertThat(publicationAuditCount(UUID.fromString(draft))).isEqualTo(1);
            call(admin, "POST", importPath(job) + "/cancel", Map.of(), 200);
            return json.readTree(publication.getContentAsString());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void assertFailedActivationRollsBack(
            String admin, String levelPath, String draft, String active, Map<String, Object> body)
            throws Exception {
        UUID target = UUID.fromString(draft);
        UUID prior = UUID.fromString(active);
        jdbc.execute(
                """
                CREATE FUNCTION qa08_reject_activation() RETURNS trigger LANGUAGE plpgsql AS $qa08$
                BEGIN
                    IF NEW.id = TG_ARGV[0]::uuid AND NEW.status = 'PUBLISHED' THEN
                        IF NOT EXISTS (SELECT 1 FROM catalog_releases
                            WHERE id = TG_ARGV[1]::uuid AND status = 'RETIRED') THEN
                            RAISE EXCEPTION 'QA08_PRIOR_NOT_RETIRED';
                        END IF;
                        RAISE EXCEPTION 'QA08_FORCED_ACTIVATION_FAILURE';
                    END IF;
                    RETURN NEW;
                END;
                $qa08$
                """);
        try {
            jdbc.execute(
                    "CREATE TRIGGER qa08_reject_activation BEFORE UPDATE ON catalog_releases"
                            + " FOR EACH ROW EXECUTE FUNCTION qa08_reject_activation('"
                            + target
                            + "', '"
                            + prior
                            + "')");
            assertThatThrownBy(
                            () ->
                                    mvc.perform(
                                            post(levelPath + "/publish")
                                                    .header("Authorization", "Bearer " + admin)
                                                    .contentType("application/json")
                                                    .content(json.writeValueAsBytes(body))))
                    .hasStackTraceContaining("QA08_FORCED_ACTIVATION_FAILURE");
            assertThat(releaseStatus(prior)).isEqualTo("PUBLISHED");
            assertThat(releaseStatus(target)).isEqualTo("DRAFT");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM catalog_release_seals WHERE release_id=?",
                                    Integer.class,
                                    target))
                    .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM published_level_snapshots"
                                            + " WHERE release_id=?",
                                    Integer.class,
                                    target))
                    .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM content_level_drafts"
                                            + " WHERE release_id=? AND closed_at IS NULL",
                                    Integer.class,
                                    target))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM dictionary_search_projections WHERE"
                                            + " release_id=?",
                                    Long.class,
                                    target))
                    .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM dictionary_search_keys WHERE"
                                            + " release_id=?",
                                    Long.class,
                                    target))
                    .isZero();
            assertThat(publicationAuditCount(target)).isZero();
            mvc.perform(get(levelPath.replace("/admin", "") + "/release"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(active));
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS qa08_reject_activation ON catalog_releases");
            jdbc.execute("DROP FUNCTION IF EXISTS qa08_reject_activation()");
        }
    }

    private String releaseStatus(UUID id) {
        return jdbc.queryForObject(
                "SELECT status FROM catalog_releases WHERE id=?", String.class, id);
    }

    private int publicationAuditCount(UUID id) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM content_audit_logs WHERE entity_id=?"
                        + " AND action='RELEASE_PUBLISHED'",
                Integer.class,
                id);
    }

    private JsonNode publishConcurrently(
            String admin, String other, String levelPath, String draft, Map<String, Object> body)
            throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first =
                    pool.submit(
                            () ->
                                    postAfterBarrier(
                                            admin, levelPath + "/publish", body, ready, start));
            var second =
                    pool.submit(
                            () ->
                                    postAfterBarrier(
                                            other, levelPath + "/publish", body, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var a = first.get(130, TimeUnit.SECONDS);
            var b = second.get(130, TimeUnit.SECONDS);
            assertThat(java.util.List.of(a.getStatus(), b.getStatus()))
                    .containsExactlyInAnyOrder(200, 409);
            UUID releaseId = UUID.fromString(draft);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM catalog_releases WHERE status='PUBLISHED'"
                                            + " AND level_id=(SELECT level_id FROM catalog_releases"
                                            + " WHERE id=?)",
                                    Integer.class,
                                    releaseId))
                    .isEqualTo(1);
            assertThat(publicationAuditCount(releaseId)).isEqualTo(1);
            var winner = a.getStatus() == 200 ? a : b;
            var result = json.readTree(winner.getContentAsString());
            assertThat(result.get("release").get("id").asText()).isEqualTo(draft);
            return result;
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private MockHttpServletResponse postAfterBarrier(
            String admin,
            String path,
            Map<String, Object> body,
            CountDownLatch ready,
            CountDownLatch start)
            throws Exception {
        ready.countDown();
        assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
        return mvc.perform(
                        post(path)
                                .header("Authorization", "Bearer " + admin)
                                .contentType("application/json")
                                .content(json.writeValueAsBytes(body)))
                .andReturn()
                .getResponse();
    }

    @AfterAll
    static void cleanup() throws IOException {
        cleanupRoot(ROOT);
    }
}
