package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.ingestion.application.port.in.ImportExecutionService;
import com.laoban.media.domain.MediaException;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.infrastructure.persistence.JdbcMediaRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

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
class MediaUploadApiTest {
    private static final String ROUTE = "/api/v1/admin/media/uploads";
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

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ImportExecutionService importExecution;
    @MockitoSpyBean JdbcMediaRepository repository;

    @Test
    void uploadRequiresOwnerAndAdminAndIsIdempotent() throws Exception {
        String admin = token("ADMIN");
        String other = token("ADMIN");
        String user = token("USER");
        byte[] png = png(0x123456);
        var declaration = declaration(png, "first-fixture");
        UUID key = UUID.randomUUID();
        mvc.perform(
                        post(ROUTE)
                                .header("Idempotency-Key", key)
                                .contentType("application/json")
                                .content(json.writeValueAsBytes(declaration)))
                .andExpect(status().isUnauthorized());
        init(user, key, declaration, 403);
        JsonNode initialized = init(admin, key, declaration, 201);
        UUID id = UUID.fromString(initialized.get("id").asText());
        assertThat(initialized.get("status").asText()).isEqualTo("INITIATED");
        assertThat(init(admin, key, declaration, 200).get("id").asText()).isEqualTo(id.toString());
        init(admin, key, declaration(png, "changed-fixture"), 409);
        mvc.perform(get(ROUTE + "/" + id).header("Authorization", "Bearer " + other))
                .andExpect(status().isNotFound());
        mvc.perform(get(ROUTE + "/" + id).header("Authorization", "Bearer " + user))
                .andExpect(status().isForbidden());
        complete(admin, id, 409);
        stage(other, id, png, 404);
        byte[] bad = png.clone();
        bad[bad.length - 1] ^= 1;
        stage(admin, id, bad, 422);
        assertThat(repository.upload(id, false).orElseThrow().status().name())
                .isEqualTo("INITIATED");
        mvc.perform(
                        put(ROUTE + "/" + id + "/content")
                                .header("Authorization", "Bearer " + admin)
                                .contentType("text/plain")
                                .content("invalid"))
                .andExpect(status().isUnsupportedMediaType());
        stage(admin, id, new byte[5 * 1024 * 1024 + 1], 413);
        assertThat(stage(admin, id, png, 200).get("status").asText()).isEqualTo("UPLOADED");
        stage(admin, id, png, 200);
        JsonNode completed = complete(admin, id, 200);
        UUID asset = UUID.fromString(completed.get("assetId").asText());
        assertThat(completed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(complete(admin, id, 200).get("assetId").asText()).isEqualTo(asset.toString());
        assertThat(stage(admin, id, png, 200).get("assetId").asText()).isEqualTo(asset.toString());
        assertThat(repository.asset(asset, false).orElseThrow().state().linkable()).isFalse();
        Path stored = ROOT.resolve(new StorageKey(MediaFormat.PNG, sha(png)).relativePath());
        assertThat(Files.readAllBytes(stored)).containsExactly(png);
        assertThat(ROOT.resolve("staging").resolve(id.toString())).doesNotExist();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND"
                                        + " entity_type='MEDIA_UPLOAD'",
                                Integer.class,
                                id))
                .isEqualTo(3);
        UUID second =
                UUID.fromString(
                        init(admin, UUID.randomUUID(), declaration(png, "second-fixture"), 201)
                                .get("id")
                                .asText());
        stage(admin, second, png, 200);
        UUID secondAsset = UUID.fromString(complete(admin, second, 200).get("assetId").asText());
        assertThat(secondAsset).isNotEqualTo(asset);
        assertThat(repository.asset(secondAsset, false).orElseThrow().object().id())
                .isEqualTo(repository.asset(asset, false).orElseThrow().object().id());
    }

    @Test
    void failedDatabaseCompletionRetainsStagingAndRetryReusesFinalBytes() throws Exception {
        String admin = token("ADMIN");
        byte[] png = png(0x456789);
        UUID id =
                UUID.fromString(
                        init(admin, UUID.randomUUID(), declaration(png, "recovery"), 201)
                                .get("id")
                                .asText());
        stage(admin, id, png, 200);
        var key = new StorageKey(MediaFormat.PNG, sha(png));
        doThrow(new MediaException(MediaException.Kind.UNAVAILABLE, "Synthetic database failure"))
                .doCallRealMethod()
                .when(repository)
                .complete(eq(id), any(UUID.class));
        complete(admin, id, 503);
        assertThat(repository.upload(id, false).orElseThrow().status().name())
                .isEqualTo("UPLOADED");
        assertThat(repository.object(key)).isEmpty();
        assertThat(ROOT.resolve(key.relativePath())).exists();
        assertThat(ROOT.resolve("staging").resolve(id.toString()).resolve(key.relativePath()))
                .exists();
        JsonNode completed = complete(admin, id, 200);
        assertThat(completed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(Files.readAllBytes(ROOT.resolve(key.relativePath()))).containsExactly(png);
        assertThat(ROOT.resolve("staging").resolve(id.toString())).doesNotExist();
    }

    @Test
    void rejectsMatchingHashForInvalidFormatAndStrictDeclaration() throws Exception {
        String admin = token("ADMIN");
        byte[] bytes = "not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID id =
                UUID.fromString(
                        init(admin, UUID.randomUUID(), declaration(bytes, "bad-format"), 201)
                                .get("id")
                                .asText());
        stage(admin, id, bytes, 422);
        assertThat(ROOT.resolve("staging").resolve(id.toString())).doesNotExist();
        var extra = new java.util.HashMap<>(declaration(bytes, "unknown-field"));
        extra.put("path", "../outside");
        init(admin, UUID.randomUUID(), extra, 400);
    }

    @Test
    void assetDecisionsAssociationsAndInheritancePreserveHistory() throws Exception {
        String admin = token("ADMIN");
        String user = token("USER");
        String prefix = "/api/v1/admin";
        byte[] picture = png(0x765432);
        UUID image = uploadFixture(admin, picture, "PNG", "MANUAL", "association-image");
        UUID audio = uploadFixture(admin, frames(), "MP3", "NATIVE", "synthetic-frames");
        UUID stroke =
                uploadFixture(
                        admin,
                        "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}"
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "HANZI_WRITER_JSON",
                        "MANUAL",
                        "synthetic-stroke");
        String imagePath = prefix + "/media/" + image;
        mvc.perform(get(imagePath + "/preview").header("Authorization", "Bearer " + user))
                .andExpect(status().isForbidden());
        mvc.perform(get(imagePath + "/preview").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(content().bytes(picture))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        var curriculum =
                call(
                        admin,
                        "POST",
                        prefix + "/curriculums",
                        Map.of(
                                "code",
                                "M_" + UUID.randomUUID().toString().substring(0, 8),
                                "name",
                                "Media fixture",
                                "version",
                                "1",
                                "description",
                                "Synthetic"),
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
                                "Media fixture",
                                "description",
                                "Synthetic",
                                "sortOrder",
                                1,
                                "targetVocabularyCount",
                                1),
                        201);
        String draft = level.get("draftId").asText(), levelId = level.get("id").asText();
        var word =
                call(
                        admin,
                        "POST",
                        prefix + "/words",
                        Map.of(
                                "draftId",
                                draft,
                                "hanzi",
                                "龥",
                                "pinyin",
                                "yù",
                                "meaningVi",
                                "Synthetic"),
                        201);
        String wordId = word.get("id").asText(), wordPath = prefix + "/words/" + wordId;
        var audioBody =
                Map.of(
                        "draftId",
                        draft,
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(
                                Map.of(
                                        "assetId",
                                        audio,
                                        "reading",
                                        "yù",
                                        "locale",
                                        "cmn",
                                        "isDefault",
                                        true)));
        call(admin, "PUT", wordPath + "/audio", audioBody, 409);
        approve(admin, audio);
        approve(admin, image);
        approve(admin, stroke);
        var assets =
                call(
                        admin,
                        "GET",
                        prefix + "/media?mediaType=IMAGE&sha256=" + sha(picture) + "&size=1",
                        null,
                        200);
        assertThat(assets.get("items").get(0).get("id").asText()).isEqualTo(image.toString());
        assertThat(assets.get("totalPages").asInt()).isEqualTo(1);
        call(
                admin,
                "PUT",
                wordPath + "/audio",
                Map.of(
                        "draftId",
                        draft,
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(
                                Map.of(
                                        "assetId",
                                        audio,
                                        "reading",
                                        "yú",
                                        "locale",
                                        "cmn",
                                        "isDefault",
                                        true))),
                400);
        var attached = call(admin, "PUT", wordPath + "/audio", audioBody, 200);
        assertThat(attached.get("revisionNo").asInt()).isEqualTo(2);
        call(admin, "PUT", wordPath + "/audio", audioBody, 409);
        var withImage =
                call(
                        admin,
                        "PUT",
                        wordPath + "/images",
                        Map.of(
                                "draftId",
                                draft,
                                "expectedRevisionNo",
                                2,
                                "items",
                                java.util.List.of(
                                        Map.of(
                                                "assetId",
                                                image,
                                                "position",
                                                0,
                                                "altText",
                                                "Synthetic"))),
                        200);
        assertThat(withImage.get("audio").size()).isEqualTo(1);
        assertThat(withImage.get("images").size()).isEqualTo(1);
        var updated =
                call(
                        admin,
                        "PATCH",
                        wordPath,
                        Map.of(
                                "draftId",
                                draft,
                                "expectedRevisionNo",
                                3,
                                "hanzi",
                                "龥",
                                "pinyin",
                                "yù",
                                "meaningVi",
                                "Edited synthetic"),
                        200);
        assertThat(updated.get("revisionNo").asInt()).isEqualTo(4);
        assertThat(repository.wordLinks(UUID.fromString(wordId), 4)).hasSize(2);
        var character =
                call(
                        admin,
                        "POST",
                        prefix + "/characters",
                        Map.of(
                                "hanzi",
                                "龥",
                                "readings",
                                java.util.List.of(Map.of("pinyin", "yù", "meaningVi", "Synthetic")),
                                "meaningVi",
                                "Synthetic",
                                "strokeCount",
                                1),
                        201);
        String charId = character.get("id").asText(), charPath = prefix + "/characters/" + charId;
        call(
                admin,
                "PUT",
                charPath + "/audio",
                Map.of(
                        "expectedRevisionNo",
                        1,
                        "items",
                        java.util.List.of(
                                Map.of(
                                        "assetId",
                                        audio,
                                        "reading",
                                        "yù",
                                        "locale",
                                        "cmn",
                                        "isDefault",
                                        true))),
                200);
        call(
                admin,
                "PUT",
                charPath + "/stroke-data",
                Map.of(
                        "expectedRevisionNo",
                        2,
                        "items",
                        java.util.List.of(
                                Map.of("assetId", stroke, "strokeVersion", "wrong-version"))),
                409);
        assertThat(repository.characterLinks(UUID.fromString(charId), 2)).hasSize(1);
        var charMedia =
                call(
                        admin,
                        "PUT",
                        charPath + "/stroke-data",
                        Map.of(
                                "expectedRevisionNo",
                                2,
                                "items",
                                java.util.List.of(
                                        Map.of("assetId", stroke, "strokeVersion", "fixture"))),
                        200);
        assertThat(charMedia.get("audio").size()).isEqualTo(1);
        var editedCharacter =
                call(
                        admin,
                        "PATCH",
                        charPath,
                        Map.of(
                                "expectedRevisionNo",
                                3,
                                "readings",
                                java.util.List.of(
                                        Map.of("pinyin", "yù", "meaningVi", "Edited synthetic")),
                                "meaningVi",
                                "Edited synthetic",
                                "strokeCount",
                                1),
                        200);
        assertThat(editedCharacter.get("revisionNo").asInt()).isEqualTo(4);
        assertThat(repository.characterLinks(UUID.fromString(charId), 4)).hasSize(2);
        call(
                admin,
                "PUT",
                wordPath + "/characters",
                Map.of(
                        "draftId",
                        draft,
                        "expectedRevisionNo",
                        4,
                        "characters",
                        java.util.List.of(
                                Map.of("characterId", charId, "position", 0, "reading", "yù"))),
                200);
        String coverage = prefix + "/levels/" + levelId + "/media-coverage?draftId=" + draft;
        var counts = call(admin, "GET", coverage, null, 200);
        assertThat(counts.get("totalWords").asInt()).isEqualTo(1);
        assertThat(counts.get("wordsWithNativeDefault").asInt()).isEqualTo(1);
        assertThat(counts.get("wordsWithImages").asInt()).isEqualTo(1);
        assertThat(counts.get("charactersWithStroke").asInt()).isEqualTo(1);
        assertThat(counts.get("charactersWithAudio").asInt()).isEqualTo(1);
        // Real API dry run: verified bytes, exact revisions, rights gate, no publication.
        var labelVersion =
                call(admin, "GET", prefix + "/levels/" + levelId, null, 200)
                        .get("rowVersion")
                        .asLong();
        call(
                admin,
                "PATCH",
                prefix + "/releases/" + draft + "/version",
                Map.of(
                        "expectedDraftVersion",
                        labelVersion,
                        "version",
                        "fixture-1",
                        "reason",
                        "Synthetic fixture"),
                200);
        String validationPath = prefix + "/levels/" + levelId + "/publish-validation";
        var validationBody = new java.util.HashMap<String, Object>();
        validationBody.put("draftId", draft);
        validationBody.put(
                "expectedDraftVersion",
                call(admin, "GET", prefix + "/levels/" + levelId, null, 200)
                        .get("rowVersion")
                        .asLong());
        validationBody.put("expectedActiveReleaseId", null);
        mvc.perform(
                        post(validationPath)
                                .contentType("application/json")
                                .content(json.writeValueAsBytes(validationBody)))
                .andExpect(status().isUnauthorized());
        call(user, "POST", validationPath, validationBody, 403);
        var first = call(admin, "POST", validationPath, validationBody, 200);
        assertThat(first.get("valid").asBoolean()).isFalse();
        assertThat(first.get("counts").get("words").asInt()).isEqualTo(1);
        assertThat(first.get("counts").get("characters").asInt()).isEqualTo(1);
        assertThat(first.get("counts").get("links").asInt()).isEqualTo(1);
        assertThat(first.get("counts").get("wordsWithDefaultAudio").asInt()).isEqualTo(1);
        assertThat(first.get("counts").get("charactersWithStroke").asInt()).isEqualTo(1);
        assertThat(first.get("contentDigest").asText()).hasSize(64);
        assertThat(first.get("issues").get(0).get("code").asText())
                .isEqualTo("TEXT_RIGHTS_REQUIRED");
        var again = call(admin, "POST", validationPath, validationBody, 200);
        assertThat(again.get("validationDigest").asText())
                .isEqualTo(first.get("validationDigest").asText());
        var rightsBody = new java.util.HashMap<String, Object>();
        rightsBody.put("contentDigest", first.get("contentDigest").asText());
        rightsBody.put("expectedDraftVersion", validationBody.get("expectedDraftVersion"));
        rightsBody.put("expectedDecisionId", null);
        rightsBody.put("status", "CLEARED");
        rightsBody.put("offlineAllowed", false);
        rightsBody.put("evidenceReference", "Synthetic test content");
        rightsBody.put("reason", "Fixture");
        call(user, "POST", prefix + "/releases/" + draft + "/text-rights", rightsBody, 403);
        call(admin, "POST", prefix + "/releases/" + draft + "/text-rights", rightsBody, 201);
        call(admin, "POST", prefix + "/releases/" + draft + "/text-rights", rightsBody, 409);
        var allowed = call(admin, "POST", validationPath, validationBody, 200);
        assertThat(allowed.get("valid").asBoolean()).isTrue();
        assertThat(allowed.get("validationDigest").asText())
                .isNotEqualTo(first.get("validationDigest").asText());
        assertThat(allowed.get("contentDigest").asText())
                .isEqualTo(first.get("contentDigest").asText());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM catalog_releases WHERE id=?",
                                String.class,
                                UUID.fromString(draft)))
                .isEqualTo("DRAFT");
        mvc.perform(get("/api/v1/words/" + wordId)).andExpect(status().isNotFound());
        var stale = new java.util.HashMap<>(validationBody);
        stale.put("expectedDraftVersion", 1);
        call(admin, "POST", validationPath, stale, 409);

        call(
                admin,
                "POST",
                prefix + "/media/" + audio + "/rights",
                Map.of(
                        "decision",
                        "RESTRICTED",
                        "reason",
                        "Synthetic revocation",
                        "expectedRowVersion",
                        3),
                200);
        assertThat(call(admin, "GET", coverage, null, 200).get("wordsWithAudio").asInt()).isZero();
        var restricted = call(admin, "POST", validationPath, validationBody, 200);
        assertThat(restricted.get("valid").asBoolean()).isFalse();
        assertThat(restricted.get("contentDigest").asText())
                .isEqualTo(allowed.get("contentDigest").asText());
        assertThat(restricted.get("validationDigest").asText())
                .isNotEqualTo(allowed.get("validationDigest").asText());

        assertThat(repository.wordLinks(UUID.fromString(wordId), 5)).hasSize(2);
        var restored =
                call(
                        admin,
                        "POST",
                        wordPath + "/restore",
                        Map.of(
                                "draftId",
                                draft,
                                "revisionNo",
                                3,
                                "expectedRevisionNo",
                                5,
                                "reason",
                                "Synthetic restore"),
                        200);
        assertThat(
                        repository.wordLinks(
                                UUID.fromString(wordId), restored.get("revisionNo").asInt()))
                .hasSize(1);
        var refs =
                call(
                        admin,
                        "GET",
                        prefix + "/media/" + audio + "/references?page=0&size=1",
                        null,
                        200);
        assertThat(refs.get("totalElements").asInt()).isGreaterThan(1);
        assertThat(refs.get("totalPages").asInt()).isGreaterThan(1);
        call(
                admin,
                "POST",
                imagePath + "/archive",
                Map.of("reason", "Synthetic archive", "expectedRowVersion", 3),
                200);
        mvc.perform(get(imagePath + "/preview").header("Authorization", "Bearer " + admin))
                .andExpect(status().isConflict());
        assertThat(call(admin, "GET", coverage, null, 200).get("wordsWithImages").asInt()).isZero();
        var changedReading =
                call(
                        admin,
                        "PATCH",
                        wordPath,
                        Map.of(
                                "draftId",
                                draft,
                                "expectedRevisionNo",
                                restored.get("revisionNo").asInt(),
                                "hanzi",
                                "龥",
                                "pinyin",
                                "yú",
                                "meaningVi",
                                "Changed synthetic"),
                        200);
        assertThat(
                        repository.wordLinks(
                                UUID.fromString(wordId), changedReading.get("revisionNo").asInt()))
                .isEmpty();
    }

    @Test
    void managedPublishDictionaryMediaRollbackAndRevocation() throws Exception {
        String admin = token("ADMIN"), user = token("USER"), prefix = "/api/v1/admin";
        byte[] audioBytes = frames();
        byte[] strokeBytes =
                "{\"strokes\":[\"M 0 0 L 1 1\"],\"medians\":[[[0,0],[1,1]]]}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID audio = uploadFixture(admin, audioBytes, "MP3", "NATIVE", "release-audio");
        UUID stroke =
                uploadFixture(
                        admin, strokeBytes, "HANZI_WRITER_JSON", "MANUAL", "release-stroke", "龦");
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
                                "Release fixture",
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
        String levelId = level.get("id").asText(), firstDraft = level.get("draftId").asText();
        String levelPath = prefix + "/levels/" + levelId;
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
                                "龦龦",
                                "pinyin",
                                "chángcháng",
                                "meaningVi",
                                "Synthetic original",
                                "topicIds",
                                java.util.List.of(topicId)),
                        201);
        String wordId = word.get("id").asText(), wordPath = prefix + "/words/" + wordId;
        var character =
                call(
                        admin,
                        "POST",
                        prefix + "/characters",
                        Map.of(
                                "hanzi",
                                "龦",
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

    private UUID uploadFixture(
            String admin, byte[] bytes, String format, String source, String reference)
            throws Exception {
        return uploadFixture(admin, bytes, format, source, reference, "龥");
    }

    private UUID uploadFixture(
            String admin,
            byte[] bytes,
            String format,
            String source,
            String reference,
            String hanzi)
            throws Exception {
        var declaration = new java.util.HashMap<>(declaration(bytes, reference));
        declaration.put("format", format);
        declaration.put("sourceType", source);
        if (format.equals("HANZI_WRITER_JSON")) {
            declaration.put("provenance", Map.of("hanzi", hanzi, "sourceVersion", "fixture"));
        }
        UUID id =
                UUID.fromString(
                        init(admin, UUID.randomUUID(), declaration, 201).get("id").asText());
        stage(admin, id, bytes, 200);
        return UUID.fromString(complete(admin, id, 200).get("assetId").asText());
    }

    private void approve(String admin, UUID id) throws Exception {
        String path = "/api/v1/admin/media/" + id;
        call(
                admin,
                "POST",
                path + "/review",
                Map.of(
                        "decision",
                        "APPROVED",
                        "reason",
                        "Synthetic fixture",
                        "expectedRowVersion",
                        1),
                200);
        call(
                admin,
                "POST",
                path + "/rights",
                Map.of(
                        "decision",
                        "CLEARED",
                        "reason",
                        "Synthetic local fixture",
                        "expectedRowVersion",
                        1),
                409);
        call(
                admin,
                "POST",
                path + "/rights",
                Map.of(
                        "decision",
                        "CLEARED",
                        "reason",
                        "Synthetic local fixture",
                        "expectedRowVersion",
                        2),
                200);
    }

    private JsonNode call(String token, String method, String path, Object body, int code)
            throws Exception {
        var request =
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                                org.springframework.http.HttpMethod.valueOf(method),
                                java.net.URI.create(path))
                        .header("Authorization", "Bearer " + token);
        if (body != null)
            request.contentType("application/json").content(json.writeValueAsBytes(body));
        return json.readTree(
                mvc.perform(request)
                        .andExpect(status().is(code))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    // Synthetic structural fixture, not an actual pronunciation recording.
    private static byte[] frames() {
        byte[] frames = new byte[834];
        for (int offset : new int[] {0, 417}) {
            frames[offset] = (byte) 0xff;
            frames[offset + 1] = (byte) 0xfb;
            frames[offset + 2] = (byte) 0x90;
        }
        return frames;
    }

    private String token(String role) throws Exception {
        UUID id = UUID.randomUUID();
        String email = id + "@example.test";
        jdbc.update(
                "INSERT INTO identity_users(id,email,password_hash,status,email_verified_at,role)"
                        + " VALUES (?,?,?,'ACTIVE',now(),?)",
                id,
                email,
                new BCryptPasswordEncoder(12).encode("Strong-Test-123!"),
                role);
        var result =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType("application/json")
                                        .content(
                                                json.writeValueAsBytes(
                                                        Map.of(
                                                                "email",
                                                                email,
                                                                "password",
                                                                "Strong-Test-123!"))))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        return json.readTree(result.getContentAsString()).get("accessToken").asText();
    }

    private JsonNode init(String token, UUID key, Object declaration, int code) throws Exception {
        return json.readTree(
                mvc.perform(
                                post(ROUTE)
                                        .header("Authorization", "Bearer " + token)
                                        .header("Idempotency-Key", key)
                                        .contentType("application/json")
                                        .content(json.writeValueAsBytes(declaration)))
                        .andExpect(status().is(code))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    private JsonNode stage(String token, UUID id, byte[] bytes, int code) throws Exception {
        return json.readTree(
                mvc.perform(
                                put(ROUTE + "/" + id + "/content")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType("application/octet-stream")
                                        .content(bytes))
                        .andExpect(status().is(code))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    private JsonNode complete(String token, UUID id, int code) throws Exception {
        return json.readTree(
                mvc.perform(
                                post(ROUTE + "/" + id + "/complete")
                                        .header("Authorization", "Bearer " + token))
                        .andExpect(status().is(code))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    private static Map<String, Object> declaration(byte[] bytes, String reference)
            throws Exception {
        return Map.of(
                "format",
                "PNG",
                "sizeBytes",
                bytes.length,
                "sha256",
                sha(bytes),
                "sourceType",
                "MANUAL",
                "provider",
                "synthetic",
                "sourceReference",
                reference,
                "licenseReference",
                "internal-fixture",
                "provenance",
                Map.of());
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static byte[] png(int rgb) throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static Path temporaryRoot() {
        try {
            return Files.createTempDirectory("laoban-media-api-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void cleanup() throws IOException {
        try (var files = Files.walk(ROOT)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(file);
            }
        }
    }
}
