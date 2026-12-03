package com.laoban.media.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.infrastructure.persistence.JdbcMediaRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = {
        "identity.enabled=true",
        "media.storage.enabled=true",
        "identity.otp-secret=synthetic-test-key-not-for-production-123",
        "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MediaRevisionCoverageE2EAuditTest {

    private static final String PREFIX = "/api/v1/admin";
    private static final Path ROOT = temporaryRoot();

    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", DB::getJdbcUrl);
        registry.add("DB_USERNAME", DB::getUsername);
        registry.add("DB_PASSWORD", DB::getPassword);
        registry.add("media.storage.root", ROOT::toString);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcMediaRepository repository;

    @Test
    void wordAndCharacterRevisionMatrixAndPinnedRevisionBehavior() throws Exception {
        String admin = token("ADMIN");
        byte[] realMp3 = generateFfmpegMp3();
        assertThat(realMp3).as("FFmpeg fixture must be available").isNotNull();
        UUID nativeAudio = approve(admin, upload(admin, "MP3", "NATIVE", realMp3));
        UUID ttsAudio = approve(admin, upload(admin, "MP3", "TTS", frames(2)));
        UUID manualAudio = approve(admin, upload(admin, "MP3", "MANUAL", frames(3)));
        UUID img1 = approve(admin, upload(admin, "PNG", "MANUAL", png(0x111111)));
        UUID img2 = approve(admin, upload(admin, "PNG", "MANUAL", png(0x222222)));
        UUID stroke1 = approve(admin, upload(admin, "HANZI_WRITER_JSON", "MANUAL",
                syntheticStroke(8), Map.of("hanzi", "学", "sourceVersion", "v1")));
        UUID stroke2 = approve(admin, upload(admin, "HANZI_WRITER_JSON", "MANUAL",
                syntheticStroke(9), Map.of("hanzi", "学", "sourceVersion", "v2")));

        var curriculum = call(admin, "POST", PREFIX + "/curriculums",
                Map.of("code", "RC_" + UUID.randomUUID().toString().substring(0, 8), "name", "RevCov", "version", "1"), 201);
        var level = call(admin, "POST", PREFIX + "/levels",
                Map.of("curriculumId", curriculum.get("id").asText(), "code", "HSK1", "name", "HSK 1", "sortOrder", 1), 201);
        String levelId = level.get("id").asText();
        String draft = level.get("draftId").asText();
        var topic = call(admin, "POST", PREFIX + "/topics",
                Map.of("levelId", levelId, "draftId", draft, "code", "T1", "name", "Topic 1", "sortOrder", 1), 201);
        String topicId = topic.get("id").asText();

        // Empty draft coverage check
        var emptyCov = call(admin, "GET", PREFIX + "/levels/" + levelId + "/media-coverage?draftId=" + draft, null, 200);
        assertThat(emptyCov.get("totalWords").asLong()).isZero();
        assertThat(emptyCov.get("totalLinkedCharacters").asLong()).isZero();

        // Draft not belonging to level -> 409
        call(admin, "GET", PREFIX + "/levels/" + UUID.randomUUID() + "/media-coverage?draftId=" + draft, null, 409);

        // Word creation (rev 1) -> attach multi audio (rev 2) -> attach image (rev 3)
        var word = call(admin, "POST", PREFIX + "/words",
                Map.of("draftId", draft, "hanzi", "学习", "traditional", "學習", "pinyin", "xué xí", "meaningVi", "Học"), 201);
        UUID wordId = UUID.fromString(word.get("id").asText());
        String wPath = PREFIX + "/words/" + wordId;

        call(admin, "PUT", wPath + "/audio", Map.of("draftId", draft, "expectedRevisionNo", 1,
                "items", List.of(
                        Map.of("assetId", nativeAudio, "reading", "xué xí", "locale", "cmn", "isDefault", true),
                        Map.of("assetId", ttsAudio, "reading", "xué xí", "locale", "cmn-CN", "isDefault", false)
                )), 200);
        var afterImg = call(admin, "PUT", wPath + "/images", Map.of("draftId", draft, "expectedRevisionNo", 2,
                "items", List.of(Map.of("assetId", img1, "position", 0, "altText", "study"))), 200);
        assertThat(afterImg.get("audio")).hasSize(2);
        assertThat(afterImg.get("images")).hasSize(1);
        // Ignore the PUT response and re-read the authoritative current revision.
        var currentMedia = call(admin, "GET", wPath + "/media?draftId=" + draft, null, 200);
        assertThat(currentMedia.get("revisionNo").asInt()).isEqualTo(3);
        assertThat(currentMedia.get("audio")).hasSize(2);
        assertThat(currentMedia.get("images")).hasSize(1);

        // Editing vi/en/notes/examples/topics preserves all 3 media links (rev 4)
        var editedMeaning = call(admin, "PATCH", wPath, Map.of(
                "draftId", draft, "expectedRevisionNo", 3,
                "hanzi", "学习", "traditional", "學習", "pinyin", "xué xí",
                "meaningVi", "Học tập", "meaningEn", "Study", "notes", "Updated",
                "examples", List.of(Map.of("hanzi", "我学习。", "pinyin", "wǒ xué xí", "meaningVi", "Tôi học.")),
                "topicIds", List.of(topicId)
        ), 200);
        assertThat(editedMeaning.get("revisionNo").asInt()).isEqualTo(4);
        assertThat(repository.wordLinks(wordId, 4)).hasSize(3);

        // Replacing audio with empty items clears ONLY audio, preserves image (rev 5)
        var clearedAudio = call(admin, "PUT", wPath + "/audio",
                Map.of("draftId", draft, "expectedRevisionNo", 4, "items", List.of()), 200);
        assertThat(clearedAudio.get("revisionNo").asInt()).isEqualTo(5);
        assertThat(clearedAudio.get("audio")).isEmpty();
        assertThat(clearedAudio.get("images")).hasSize(1);

        // Re-attach audio (rev 6), then change traditional -> drops all media (rev 7)
        call(admin, "PUT", wPath + "/audio", Map.of("draftId", draft, "expectedRevisionNo", 5,
                "items", List.of(Map.of("assetId", manualAudio, "reading", "xué xí", "locale", "cmn", "isDefault", true))), 200);
        var tradChanged = call(admin, "PATCH", wPath, Map.of(
                "draftId", draft, "expectedRevisionNo", 6,
                "hanzi", "学习", "traditional", "学习", "pinyin", "xué xí", "meaningVi", "Học tập"
        ), 200);
        assertThat(tradChanged.get("revisionNo").asInt()).isEqualTo(7);
        assertThat(repository.wordLinks(wordId, 7)).isEmpty();

        // Read current links after a potentially lost PUT response, plus historical revision.
        var fetchedWord = call(admin, "GET", wPath + "/media?draftId=" + draft, null, 200);
        var historical = call(admin, "GET", wPath + "/media?draftId=" + draft + "&revisionNo=6", null, 200);
        assertThat(fetchedWord.get("revisionNo").asInt()).isGreaterThan(6);
        assertThat(historical.get("revisionNo").asInt()).isEqualTo(6);
        assertThat(historical.get("audio").size()).isGreaterThan(0);
        assertThat(historical.get("images").size()).isGreaterThan(0);
        call(admin, "GET", wPath + "/media?draftId=" + draft + "&revisionNo=99999", null, 404);

        // Restore rev 6 (rev 8), verify rev 6 media restored (manualAudio + img1)
        var restored = call(admin, "POST", wPath + "/restore",
                Map.of("draftId", draft, "revisionNo", 6, "expectedRevisionNo", 7, "reason", "Restore media"), 200);
        assertThat(restored.get("revisionNo").asInt()).isEqualTo(8);
        assertThat(repository.wordLinks(wordId, 8)).hasSize(2);

        // Verify rev 3, 4, 5, 6, 7 remain immutable in DB
        assertThat(repository.wordLinks(wordId, 3)).hasSize(3);
        assertThat(repository.wordLinks(wordId, 5)).hasSize(1);

        // Character multi-reading + stroke + pinned revision test
        var ch1 = call(admin, "POST", PREFIX + "/characters",
                Map.of("hanzi", "学", "traditional", "學", "strokeCount", 8, "meaningVi", "Học",
                        "readings", List.of(
                                Map.of("pinyin", "xué", "meaningVi", "Học"),
                                Map.of("pinyin", "xiào", "meaningVi", "Bắt chước")
                        )), 201);
        UUID ch1Id = UUID.fromString(ch1.get("id").asText());
        String ch1Path = PREFIX + "/characters/" + ch1Id;
        var chXi = call(admin, "POST", PREFIX + "/characters",
                Map.of("hanzi", "习", "traditional", "習", "strokeCount", 3, "meaningVi", "Tập",
                        "readings", List.of(Map.of("pinyin", "xí", "meaningVi", "Tập"))), 201);
        UUID chXiId = UUID.fromString(chXi.get("id").asText());
        var chSheng = call(admin, "POST", PREFIX + "/characters",
                Map.of("hanzi", "生", "strokeCount", 5, "meaningVi", "Sinh",
                        "readings", List.of(Map.of("pinyin", "shēng", "meaningVi", "Sinh"))), 201);
        UUID chShengId = UUID.fromString(chSheng.get("id").asText());

        UUID wrongHanzi = approve(admin, upload(admin, "HANZI_WRITER_JSON", "MANUAL",
                syntheticStroke(8), Map.of("hanzi", "国", "sourceVersion", "v1")));
        // Attach audio for both readings + stroke1 -> rev 3
        call(admin, "PUT", ch1Path + "/audio", Map.of("expectedRevisionNo", 1,
                "items", List.of(
                        Map.of("assetId", nativeAudio, "reading", "xué", "locale", "cmn", "isDefault", true),
                        Map.of("assetId", ttsAudio, "reading", "xiào", "locale", "cmn", "isDefault", true)
                )), 200);
        call(admin, "PUT", ch1Path + "/stroke-data", Map.of("expectedRevisionNo", 2,
                "items", List.of(Map.of("assetId", wrongHanzi, "strokeVersion", "v1"))), 409);
        call(admin, "PUT", ch1Path + "/stroke-data", Map.of("expectedRevisionNo", 2,
                "items", List.of(Map.of("assetId", stroke2, "strokeVersion", "v2"))), 409);
        call(admin, "PUT", ch1Path + "/stroke-data", Map.of("expectedRevisionNo", 2,
                "items", List.of(Map.of("assetId", stroke1, "strokeVersion", "v1"))), 200);

        // Link word to ch1 at rev 3 (pinned at rev 3!) and chXi at rev 1
        call(admin, "PUT", wPath + "/characters", Map.of("draftId", draft, "expectedRevisionNo", 8,
                "characters", List.of(
                        Map.of("characterId", ch1Id, "position", 0, "reading", "xué"),
                        Map.of("characterId", chXiId, "position", 1, "reading", "xí")
                )), 200);

        // Update ch1: remove reading 'xiào' & change strokeCount 8 -> 9 (rev 4): keeps 'xué' audio, drops 'xiào' audio & stroke!
        var chUpdated = call(admin, "PATCH", ch1Path, Map.of(
                "expectedRevisionNo", 3, "traditional", "學", "strokeCount", 9, "meaningVi", "Học edited",
                "readings", List.of(Map.of("pinyin", "xué", "meaningVi", "Học"))
        ), 200);
        assertThat(chUpdated.get("revisionNo").asInt()).isEqualTo(4);
        assertThat(repository.characterLinks(ch1Id, 4)).hasSize(1);
        assertThat(repository.characterLinks(ch1Id, 4).getFirst().reading()).isEqualTo("xué");

        // Replace stroke2 on ch1 rev 4 -> rev 5
        call(admin, "PUT", ch1Path + "/stroke-data", Map.of("expectedRevisionNo", 4,
                "items", List.of(Map.of("assetId", stroke2, "strokeVersion", "v2"))), 200);

        var currentCharacter = call(admin, "GET", ch1Path + "/media", null, 200);
        var historicalCharacter = call(admin, "GET", ch1Path + "/media?revisionNo=3", null, 200);
        assertThat(currentCharacter.get("revisionNo").asInt()).isEqualTo(5);
        assertThat(currentCharacter.get("audio")).hasSize(1);
        assertThat(historicalCharacter.get("audio")).hasSize(2);
        assertThat(historicalCharacter.get("strokeData")).hasSize(1);
        call(admin, "GET", ch1Path + "/media?revisionNo=99999", null, 404);

        // Word2 links to ch1 rev 5 and chSheng rev 1 (so draft now has ch1 rev 3, ch1 rev 5, chXi rev 1, chSheng rev 1 = 4 distinct character revisions!)
        var word2 = call(admin, "POST", PREFIX + "/words",
                Map.of("draftId", draft, "hanzi", "学生", "pinyin", "xué shēng", "meaningVi", "Sinh viên"), 201);
        call(admin, "PUT", PREFIX + "/words/" + word2.get("id").asText() + "/characters",
                Map.of("draftId", draft, "expectedRevisionNo", 1,
                        "characters", List.of(
                                Map.of("characterId", ch1Id, "position", 0, "reading", "xué"),
                                Map.of("characterId", chShengId, "position", 1, "reading", "shēng")
                        )), 200);

        // Coverage counts: 2 words, word1 has MANUAL default audio (so wordsWithDefaultAudio=1, NativeDefault=0, TtsDefault=0),
        // word1 has image (wordsWithImages=1), 4 distinct linked character revisions (ch1 rev 3 & rev 5 have stroke+audio, chXi & chSheng have neither)
        var cov = call(admin, "GET", PREFIX + "/levels/" + levelId + "/media-coverage?draftId=" + draft, null, 200);
        assertThat(cov.get("totalWords").asLong()).isEqualTo(2);
        assertThat(cov.get("wordsWithAudio").asLong()).isEqualTo(1);
        assertThat(cov.get("wordsWithDefaultAudio").asLong()).isEqualTo(1);
        assertThat(cov.get("wordsWithNativeDefault").asLong()).isZero();
        assertThat(cov.get("wordsWithTtsDefault").asLong()).isZero();
        assertThat(cov.get("wordsWithImages").asLong()).isEqualTo(1);
        assertThat(cov.get("totalLinkedCharacters").asLong()).isEqualTo(4);
        assertThat(cov.get("charactersWithStroke").asLong()).isEqualTo(2);
        assertThat(cov.get("charactersWithAudio").asLong()).isEqualTo(2);

        // Archive stroke2 -> rev 5 loses eligible stroke in coverage, rev 3 still has stroke1!
        call(admin, "POST", PREFIX + "/media/" + stroke2 + "/archive",
                Map.of("reason", "Archive stroke2", "expectedRowVersion", 3), 200);
        var covAfterArchive = call(admin, "GET", PREFIX + "/levels/" + levelId + "/media-coverage?draftId=" + draft, null, 200);
        assertThat(covAfterArchive.get("charactersWithStroke").asLong()).isEqualTo(1);

        // Reject img1 -> word1 loses image in coverage & cannot be inherited on restore!
        call(admin, "POST", PREFIX + "/media/" + img1 + "/review",
                Map.of("decision", "REJECTED", "reason", "Late rejection", "expectedRowVersion", 3), 200);
        var covAfterReject = call(admin, "GET", PREFIX + "/levels/" + levelId + "/media-coverage?draftId=" + draft, null, 200);
        assertThat(covAfterReject.get("wordsWithImages").asLong()).isZero();

        // Replace word1 image with img2, then restore to rev 3 (which had img1): img1 is REJECTED so not resurrected
        call(admin, "PUT", wPath + "/images", Map.of("draftId", draft, "expectedRevisionNo", 9,
                "items", List.of(Map.of("assetId", img2, "position", 0))), 200);
        var postRestore = call(admin, "POST", wPath + "/restore",
                Map.of("draftId", draft, "revisionNo", 3, "expectedRevisionNo", 10, "reason", "Restore rev 3"), 200);
        assertThat(repository.wordLinks(wordId, postRestore.get("revisionNo").asInt()))
                .extracting(l -> l.assetId())
                .doesNotContain(img1);
    }

    @Test
    void reconcileAfterLostResponsePreservesManualAudioAndRejectsStaleRevision() throws Exception {
        String admin = token("ADMIN");
        UUID manual = approve(admin, upload(admin, "MP3", "MANUAL", frames(21)));
        UUID imported = approve(admin, upload(admin, "MP3", "TTS", frames(22)));
        var curriculum = call(admin, "POST", PREFIX + "/curriculums",
            Map.of("code", "REC_" + UUID.randomUUID().toString().substring(0, 8),
                "name", "Reconciliation fixture", "version", "1"), 201);
        var level = call(admin, "POST", PREFIX + "/levels",
            Map.of("curriculumId", curriculum.get("id").asText(), "code", "HSK1",
                "name", "Reconciliation fixture", "sortOrder", 1), 201);
        String draft = level.get("draftId").asText();
        var word = call(admin, "POST", PREFIX + "/words",
            Map.of("draftId", draft, "hanzi", "你好", "pinyin", "nǐ hǎo", "meaningVi", "Synthetic"), 201);
        String path = PREFIX + "/words/" + word.get("id").asText();
        var manualLink = Map.of("assetId", manual, "reading", "nǐ hǎo", "locale", "cmn", "isDefault", true);
        // Discard the successful write response as if the client disconnected.
        call(admin, "PUT", path + "/audio", Map.of("draftId", draft, "expectedRevisionNo", 1,
            "items", List.of(manualLink)), 200);
        var snapshot = call(admin, "GET", path + "/media?draftId=" + draft, null, 200);
        assertThat(snapshot.get("revisionNo").asInt()).isEqualTo(2);
        assertThat(snapshot.get("audio").get(0).get("assetId").asText()).isEqualTo(manual.toString());
        var merged = json.createArrayNode();
        snapshot.get("audio").forEach(merged::add);
        merged.add(json.valueToTree(Map.of("assetId", imported, "reading", "nǐ hǎo",
            "locale", "cmn", "isDefault", false)));
        var request = Map.of("draftId", draft, "expectedRevisionNo", 2, "items", merged);
        call(admin, "PUT", path + "/audio", request, 200);
        call(admin, "PUT", path + "/audio", request, 409);
        var reconciled = call(admin, "GET", path + "/media?draftId=" + draft, null, 200);
        assertThat(reconciled.get("revisionNo").asInt()).isEqualTo(3);
        assertThat(reconciled.get("audio")).hasSize(2);
        assertThat(reconciled.get("audio").get(0).get("assetId").asText()).isEqualTo(manual.toString());
        assertThat(reconciled.get("audio").get(0).get("isDefault").asBoolean()).isTrue();
        assertThat(reconciled.get("audio").get(1).get("assetId").asText()).isEqualTo(imported.toString());
    }

    @Test
    void benchmark504WordsAndExplainAnalyze() throws Exception {
        String admin = token("ADMIN");
        UUID audio = approve(admin, upload(admin, "MP3", "NATIVE", frames(9)));
        var curriculum = call(admin, "POST", PREFIX + "/curriculums",
                Map.of("code", "BM_" + UUID.randomUUID().toString().substring(0, 8), "name", "Bench", "version", "1"), 201);
        var level = call(admin, "POST", PREFIX + "/levels",
                Map.of("curriculumId", curriculum.get("id").asText(), "code", "BM1", "name", "Bench", "sortOrder", 1), 201);
        UUID levelId = UUID.fromString(level.get("id").asText());
        UUID draftId = UUID.fromString(level.get("draftId").asText());
        UUID actorId = jdbc.queryForObject("SELECT id FROM identity_users LIMIT 1", UUID.class);

        // Seed 504 words + media links directly in test DB inside transactions (to satisfy xid8 trigger)
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(
                        jdbc.getDataSource()
                )
        );
        tx.executeWithoutResult(status -> {
            for (int i = 0; i < 504; i++) {
                UUID wId = UUID.randomUUID();
                String hanzi = "词" + i;
                String pinyin = "ci" + i;
                jdbc.update("INSERT INTO words(id) VALUES (?)", wId);
                jdbc.update(
                        """
                        INSERT INTO word_revisions(word_id, revision_no, hanzi, pinyin, meaning_vi,
                            search_hanzi, search_pinyin, search_meaning, created_by)
                        VALUES (?, 1, ?, ?, 'Bench', ?, ?, 'bench', ?)
                        """,
                        wId, hanzi, pinyin, hanzi, pinyin, actorId
                );
                jdbc.update("INSERT INTO release_words(release_id, word_id, revision_no) VALUES (?, ?, 1)", draftId, wId);
                jdbc.update(
                        """
                        INSERT INTO word_revision_media(id, word_id, revision_no, asset_id, media_type, reading, locale, is_default)
                        VALUES (?, ?, 1, ?, 'AUDIO', ?, 'cmn', true)
                        """,
                        UUID.randomUUID(), wId, audio, pinyin
                );
            }
        });

        long t0 = System.nanoTime();
        var cov = repository.coverage(levelId, draftId);
        long covMs = (System.nanoTime() - t0) / 1_000_000;
        assertThat(cov.totalWords()).isEqualTo(504);
        assertThat(cov.wordsWithAudio()).isEqualTo(504);

        long t1 = System.nanoTime();
        var refs = repository.references(audio, 0, 50);
        long refsMs = (System.nanoTime() - t1) / 1_000_000;
        assertThat(refs.totalElements()).isEqualTo(504);

        List<String> covPlan = jdbc.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) " + JdbcMediaRepository.COVERAGE_SQL,
                String.class,
                draftId
        );
        System.out.println("QA_BENCH_504_COVERAGE_MS=" + covMs);
        System.out.println("QA_BENCH_504_REFERENCES_MS=" + refsMs);
        System.out.println("QA_EXPLAIN_COVERAGE:\n" + String.join("\n", covPlan));
    }

    @Test
    void characterAssociationRejectsMediaRestrictedSincePreflightWithoutNewRevision() throws Exception {
        String admin = token("ADMIN");
        UUID audio = approve(admin, upload(admin, "MP3", "MANUAL", frames(37)));
        UUID stroke = approve(admin, upload(admin, "HANZI_WRITER_JSON", "MANUAL",
            syntheticStroke(1), Map.of("hanzi", "丂", "sourceVersion", "fixture")));
        var ch = call(admin, "POST", PREFIX + "/characters",
            Map.of("hanzi", "丂", "strokeCount", 1, "meaningVi", "Synthetic",
                "readings", List.of(Map.of("pinyin", "kǎo", "meaningVi", "Synthetic"))), 201);
        String chPath = PREFIX + "/characters/" + ch.get("id").asText();
        var recording = Map.of("assetId", audio, "reading", "kǎo", "locale", "cmn", "isDefault", true);
        call(admin, "PUT", chPath + "/audio", Map.of("expectedRevisionNo", 1, "items", List.of(recording)), 200);
        var curriculum = call(admin, "POST", PREFIX + "/curriculums",
            Map.of("code", "PRES_" + UUID.randomUUID().toString().substring(0,8),
                "name", "Preservation fixture", "version", "1"), 201);
        var level = call(admin, "POST", PREFIX + "/levels",
            Map.of("curriculumId", curriculum.get("id").asText(), "code", "HSK1",
                "name", "Preservation fixture", "sortOrder", 1), 201);
        String draft = level.get("draftId").asText();
        var word = call(admin, "POST", PREFIX + "/words",
            Map.of("draftId", draft, "hanzi", "丂", "pinyin", "kǎo", "meaningVi", "Synthetic"), 201);
        String wordPath = PREFIX + "/words/" + word.get("id").asText();
        call(admin, "PUT", wordPath + "/audio",
            Map.of("draftId", draft, "expectedRevisionNo", 1, "items", List.of(recording)), 200);
        // Deterministic interleaving: preflight reads succeed, then restriction commits before PUT.
        var beforeWord = call(admin, "GET", wordPath + "/media?draftId=" + draft, null, 200);
        var beforeChar = call(admin, "GET", chPath + "/media", null, 200);
        call(admin, "POST", PREFIX + "/media/" + audio + "/rights",
            Map.of("decision", "RESTRICTED", "reason", "Synthetic concurrent restriction", "expectedRowVersion", 3), 200);
        call(admin, "PUT", wordPath + "/characters", Map.of("draftId", draft, "expectedRevisionNo", 2,
            "characters", List.of(Map.of("characterId", ch.get("id").asText(), "position", 0,
                "reading", "kǎo", "expectedCharacterRevisionNo", 2))), 409);
        call(admin, "PUT", chPath + "/stroke-data", Map.of("expectedRevisionNo", 2,
            "items", List.of(Map.of("assetId", stroke, "strokeVersion", "fixture"))), 409);
        assertThat(call(admin, "GET", wordPath + "/media?draftId=" + draft, null, 200)).isEqualTo(beforeWord);
        assertThat(call(admin, "GET", chPath + "/media", null, 200)).isEqualTo(beforeChar);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM word_revisions WHERE word_id=?", Integer.class,
            UUID.fromString(word.get("id").asText()))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM character_revisions WHERE character_id=?", Integer.class,
            UUID.fromString(ch.get("id").asText()))).isEqualTo(2);
    }

    @Test
    void characterAudioPreservesEligibleStrokeAndRejectsRestrictedStrokeWithoutRevision() throws Exception {
        String admin = token("ADMIN");
        UUID stroke = approve(admin, upload(admin, "HANZI_WRITER_JSON", "MANUAL",
            syntheticStroke(2), Map.of("hanzi", "丆", "sourceVersion", "fixture")));
        UUID audio = approve(admin, upload(admin, "MP3", "MANUAL", frames(38)));
        var ch = call(admin, "POST", PREFIX + "/characters",
            Map.of("hanzi", "丆", "strokeCount", 2, "meaningVi", "Synthetic",
                "readings", List.of(Map.of("pinyin", "hǎn", "meaningVi", "Synthetic"))), 201);
        UUID id = UUID.fromString(ch.get("id").asText());
        String path = PREFIX + "/characters/" + id;
        var strokeMedia = call(admin, "PUT", path + "/stroke-data",
            Map.of("expectedRevisionNo", 1,
                "items", List.of(Map.of("assetId", stroke, "strokeVersion", "fixture"))), 200);
        var recording = Map.of("assetId", audio, "reading", "hǎn", "locale", "cmn", "isDefault", true);
        var before = call(admin, "PUT", path + "/audio",
            Map.of("expectedRevisionNo", 2, "items", List.of(recording)), 200);
        assertThat(before.get("strokeData")).isEqualTo(strokeMedia.get("strokeData"));
        assertThat(before.get("revisionNo").asInt()).isEqualTo(3);
        call(admin, "POST", PREFIX + "/media/" + stroke + "/rights",
            Map.of("decision", "RESTRICTED", "reason", "Synthetic restriction",
                "expectedRowVersion", 3), 200);
        // Even explicit removal of audio must not silently remove the other slot.
        call(admin, "PUT", path + "/audio",
            Map.of("expectedRevisionNo", 3, "items", List.of()), 409);
        call(admin, "PUT", path + "/audio",
            Map.of("expectedRevisionNo", 3, "items", List.of(recording)), 409);
        assertThat(call(admin, "GET", path + "/media", null, 200)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM character_revisions WHERE character_id=?",
            Integer.class, id)).isEqualTo(3);
        // Explicitly replacing/removing the restricted slot itself is still possible.
        var repaired = call(admin, "PUT", path + "/stroke-data",
            Map.of("expectedRevisionNo", 3, "items", List.of()), 200);
        assertThat(repaired.get("strokeData").isEmpty()).isTrue();
        assertThat(repaired.get("audio")).isEqualTo(before.get("audio"));
        assertThat(repaired.get("revisionNo").asInt()).isEqualTo(4);
    }

    private byte[] generateFfmpegMp3() throws Exception {
        Path out = ROOT.resolve("qa-ffmpeg-e2e.mp3");
        try {
            Process p = new ProcessBuilder(
                    "ffmpeg", "-y", "-f", "lavfi", "-i", "sine=frequency=520:duration=0.4",
                    "-ar", "44100", "-ac", "1", "-b:a", "128k", out.toString()
            ).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            int exit = p.waitFor();
            if (exit == 0 && Files.exists(out)) {
                byte[] bytes = Files.readAllBytes(out);
                Files.deleteIfExists(out);
                return bytes;
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private byte[] syntheticStroke(int count) throws Exception {
        return json.writeValueAsBytes(Map.of(
            "strokes", java.util.Collections.nCopies(count, "M 0 0 L 1 1"),
            "medians", java.util.Collections.nCopies(count, List.of(List.of(0, 0), List.of(1, 1)))));
    }

    private UUID upload(String token, String format, String sourceType, byte[] bytes) throws Exception {
        return upload(token, format, sourceType, bytes, Map.of());
    }

    private UUID upload(String token, String format, String sourceType, byte[] bytes,
                        Map<String, Object> provenance) throws Exception {
        var decl = Map.of(
                "format", format,
                "sizeBytes", bytes.length,
                "sha256", sha(bytes),
                "sourceType", sourceType,
                "provider", "qa-e2e",
                "sourceReference", "e2e-" + UUID.randomUUID(),
                "licenseReference", "internal-qa",
                "provenance", provenance
        );
        String initResp = mvc.perform(post(PREFIX + "/media/uploads")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(json.writeValueAsBytes(decl)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID id = UUID.fromString(json.readTree(initResp).get("id").asText());
        mvc.perform(MockMvcRequestBuilders.put(PREFIX + "/media/uploads/" + id + "/content")
                .header("Authorization", "Bearer " + token)
                .contentType("application/octet-stream")
                .content(bytes))
                .andExpect(status().isOk());
        String comp = mvc.perform(post(PREFIX + "/media/uploads/" + id + "/complete")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(json.readTree(comp).get("assetId").asText());
    }

    private UUID approve(String token, UUID assetId) throws Exception {
        call(token, "POST", PREFIX + "/media/" + assetId + "/review",
                Map.of("decision", "APPROVED", "reason", "QA", "expectedRowVersion", 1), 200);
        call(token, "POST", PREFIX + "/media/" + assetId + "/rights",
                Map.of("decision", "CLEARED", "reason", "QA", "expectedRowVersion", 2), 200);
        return assetId;
    }

    private JsonNode call(String token, String method, String path, Object body, int expected) throws Exception {
        var req = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(path))
                .header("Authorization", "Bearer " + token);
        if (body != null) {
            req.contentType("application/json").content(json.writeValueAsBytes(body));
        }
        String resp = mvc.perform(req)
                .andExpect(status().is(expected))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return resp.isBlank() ? null : json.readTree(resp);
    }

    private String token(String role) throws Exception {
        UUID id = UUID.randomUUID();
        String email = id + "@example.test";
        jdbc.update(
                "INSERT INTO identity_users(id, email, password_hash, status, email_verified_at, role) VALUES (?, ?, ?, 'ACTIVE', now(), ?)",
                id,
                email,
                new BCryptPasswordEncoder(12).encode("Strong-Test-123!"),
                role
        );
        String resp = mvc.perform(post("/api/v1/auth/login")
                .contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("email", email, "password", "Strong-Test-123!"))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return json.readTree(resp).get("accessToken").asText();
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static byte[] frames(int marker) {
        byte[] f = new byte[834];
        for (int off : new int[]{0, 417}) {
            f[off] = (byte) 0xff;
            f[off + 1] = (byte) 0xfb;
            f[off + 2] = (byte) 0x90;
        }
        f[10] = (byte) marker;
        return f;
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
            return Files.createTempDirectory("laoban-qa-e2e-");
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
