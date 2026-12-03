package com.laoban.media.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
class MediaConcurrencyAuditTest {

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

    @Test
    void uploadInitializationStageAndCompletionConcurrency() throws Exception {
        String adminA = token("ADMIN");
        String adminB = token("ADMIN");
        byte[] png1 = png(0x010203);
        UUID key1 = UUID.randomUUID();
        var decl1 = decl("PNG", "MANUAL", png1, "conc-init");

        // 1. Concurrent identical initialize requests (4 threads) -> 1x 201, 3x 200, same uploadId
        List<MockHttpServletRequestBuilder> initReqs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            initReqs.add(MockMvcRequestBuilders.post(PREFIX + "/media/uploads")
                    .header("Authorization", "Bearer " + adminA)
                    .header("Idempotency-Key", key1)
                    .contentType("application/json")
                    .content(json.writeValueAsBytes(decl1)));
        }
        List<MvcResult> initResults = runConcurrent(initReqs);
        List<Integer> initStatuses = initResults.stream().map(r -> r.getResponse().getStatus()).toList();
        assertThat(initStatuses).containsExactlyInAnyOrder(201, 200, 200, 200);
        List<String> ids = new ArrayList<>();
        for (MvcResult r : initResults) {
            ids.add(json.readTree(r.getResponse().getContentAsString()).get("id").asText());
        }
        assertThat(ids).containsOnly(ids.getFirst());
        UUID uploadId = UUID.fromString(ids.getFirst());

        // 2. Concurrent initialize with same key & different declaration -> 201 + 409
        UUID conflictKey = UUID.randomUUID();
        byte[] png2 = png(0x040506);
        List<MvcResult> conflictResults = runConcurrent(List.of(
                MockMvcRequestBuilders.post(PREFIX + "/media/uploads")
                        .header("Authorization", "Bearer " + adminA)
                        .header("Idempotency-Key", conflictKey)
                        .contentType("application/json")
                        .content(json.writeValueAsBytes(decl("PNG", "MANUAL", png2, "branch-a"))),
                MockMvcRequestBuilders.post(PREFIX + "/media/uploads")
                        .header("Authorization", "Bearer " + adminA)
                        .header("Idempotency-Key", conflictKey)
                        .contentType("application/json")
                        .content(json.writeValueAsBytes(decl("PNG", "MANUAL", png2, "branch-b")))
        ));
        assertThat(conflictResults.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(201, 409);

        // 3. Concurrent stage on same upload UUID (3 threads) -> all 200, status UPLOADED
        List<MockHttpServletRequestBuilder> stageReqs = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            stageReqs.add(MockMvcRequestBuilders.put(PREFIX + "/media/uploads/" + uploadId + "/content")
                    .header("Authorization", "Bearer " + adminA)
                    .contentType("application/octet-stream")
                    .content(png1));
        }
        List<MvcResult> stageResults = runConcurrent(stageReqs);
        assertThat(stageResults.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsOnly(200);

        // 4. Concurrent complete on same upload UUID (4 threads) -> all 200 with SAME assetId, 1 asset row
        List<MockHttpServletRequestBuilder> completeReqs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            completeReqs.add(MockMvcRequestBuilders.post(PREFIX + "/media/uploads/" + uploadId + "/complete")
                    .header("Authorization", "Bearer " + adminA));
        }
        List<MvcResult> completeResults = runConcurrent(completeReqs);
        assertThat(completeResults.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsOnly(200);
        List<String> assetIds = new ArrayList<>();
        for (MvcResult r : completeResults) {
            assetIds.add(json.readTree(r.getResponse().getContentAsString()).get("assetId").asText());
        }
        assertThat(assetIds).containsOnly(assetIds.getFirst());

        // Repeat with fresh digests to exercise both unique-index race paths.
        for (int round = 0; round < 8; round++) {
            byte[] sharedBytes = png(0x708090 + round);
            UUID upA = initAndStage(adminA, "PNG", "MANUAL", sharedBytes, "shared-a-" + round);
            UUID upB = initAndStage(adminB, "PNG", "MANUAL", sharedBytes, "shared-b-" + round);
            List<MvcResult> sharedCompletes = runConcurrent(List.of(
                    MockMvcRequestBuilders.post(PREFIX + "/media/uploads/" + upA + "/complete")
                            .header("Authorization", "Bearer " + adminA),
                    MockMvcRequestBuilders.post(PREFIX + "/media/uploads/" + upB + "/complete")
                            .header("Authorization", "Bearer " + adminB)
            ));
            assertThat(sharedCompletes.stream().map(r -> r.getResponse().getStatus()).toList())
                    .containsOnly(200);
            String assetA = json.readTree(sharedCompletes.get(0).getResponse().getContentAsString()).get("assetId").asText();
            String assetB = json.readTree(sharedCompletes.get(1).getResponse().getContentAsString()).get("assetId").asText();
            assertThat(assetA).isNotEqualTo(assetB);
            String shaShared = sha(sharedBytes);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM media_objects WHERE sha256=?",
                    Integer.class,
                    shaShared
            )).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM media_assets a JOIN media_objects o ON o.id=a.object_id WHERE o.sha256=?",
                    Integer.class,
                    shaShared
            )).isEqualTo(2);
        }
    }

    @Test
    void assetLifecycleConcurrencyPreventsLostUpdatesAndInvalidLinks() throws Exception {
        String adminA = token("ADMIN");
        String adminB = token("ADMIN");

        // Concurrent review by 2 admins on same row_version -> 200 + 409
        UUID asset1 = uploadAsset(adminA, "PNG", "MANUAL", png(0x111213));
        List<MvcResult> revResults = runConcurrent(List.of(
                jsonReq(adminA, "POST", PREFIX + "/media/" + asset1 + "/review",
                        Map.of("decision", "APPROVED", "reason", "Admin A", "expectedRowVersion", 1)),
                jsonReq(adminB, "POST", PREFIX + "/media/" + asset1 + "/review",
                        Map.of("decision", "REJECTED", "reason", "Admin B", "expectedRowVersion", 1))
        ));
        assertThat(revResults.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(200, 409);
        assertThat(jdbc.queryForObject(
                "SELECT row_version FROM media_assets WHERE id=?",
                Long.class,
                asset1
        )).isEqualTo(2L);

        // Concurrent review + rights on same row_version -> 200 + 409
        UUID asset2 = uploadAsset(adminA, "PNG", "MANUAL", png(0x141516));
        List<MvcResult> revRightsResults = runConcurrent(List.of(
                jsonReq(adminA, "POST", PREFIX + "/media/" + asset2 + "/review",
                        Map.of("decision", "APPROVED", "reason", "Review", "expectedRowVersion", 1)),
                jsonReq(adminB, "POST", PREFIX + "/media/" + asset2 + "/rights",
                        Map.of("decision", "CLEARED", "reason", "Rights", "expectedRowVersion", 1))
        ));
        assertThat(revRightsResults.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(200, 409);

        // Concurrent review + archive on same row_version -> 200 + 409
        UUID asset3 = uploadAsset(adminA, "PNG", "MANUAL", png(0x171819));
        List<MvcResult> revArchiveResults = runConcurrent(List.of(
                jsonReq(adminA, "POST", PREFIX + "/media/" + asset3 + "/review",
                        Map.of("decision", "APPROVED", "reason", "Review", "expectedRowVersion", 1)),
                jsonReq(adminB, "POST", PREFIX + "/media/" + asset3 + "/archive",
                        Map.of("reason", "Archive", "expectedRowVersion", 1))
        ));
        assertThat(revArchiveResults.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(200, 409);

        // Concurrent archive + preview -> only 200 or 409, never 500
        UUID asset4 = uploadAsset(adminA, "PNG", "MANUAL", png(0x202122));
        List<MvcResult> previewArchive = runConcurrent(List.of(
                MockMvcRequestBuilders.get(PREFIX + "/media/" + asset4 + "/preview")
                        .header("Authorization", "Bearer " + adminA),
                jsonReq(adminB, "POST", PREFIX + "/media/" + asset4 + "/archive",
                        Map.of("reason", "Archive", "expectedRowVersion", 1))
        ));
        List<Integer> paStatuses = previewArchive.stream().map(r -> r.getResponse().getStatus()).toList();
        assertThat(paStatuses.get(0)).isIn(200, 409);
        assertThat(paStatuses.get(1)).isEqualTo(200);
    }

    @Test
    void contentAndMediaAssociationConcurrencyAvoidsDeadlocksAndLostUpdates() throws Exception {
        String adminA = token("ADMIN");
        String adminB = token("ADMIN");
        UUID audio1 = approveAsset(adminA, uploadAsset(adminA, "MP3", "NATIVE", frames()));
        UUID audio2 = approveAsset(adminA, uploadAsset(adminA, "MP3", "TTS", frames2()));

        var curriculum = call(adminA, "POST", PREFIX + "/curriculums",
                Map.of("code", "C_" + UUID.randomUUID().toString().substring(0, 8), "name", "Conc", "version", "1"), 201);
        var level = call(adminA, "POST", PREFIX + "/levels",
                Map.of("curriculumId", curriculum.get("id").asText(), "code", "L1", "name", "L1", "sortOrder", 1), 201);
        String draft = level.get("draftId").asText();

        var word = call(adminA, "POST", PREFIX + "/words",
                Map.of("draftId", draft, "hanzi", "好", "pinyin", "hǎo", "meaningVi", "Tốt"), 201);
        String wordId = word.get("id").asText();

        // 1. Concurrent PUT /words/{id}/audio x 2 on expectedRevisionNo=1 -> 200 + 409
        List<MvcResult> twoAudio = runConcurrent(List.of(
                jsonReq(adminA, "PUT", PREFIX + "/words/" + wordId + "/audio",
                        Map.of("draftId", draft, "expectedRevisionNo", 1,
                                "items", List.of(Map.of("assetId", audio1, "reading", "hǎo", "locale", "cmn", "isDefault", true)))),
                jsonReq(adminB, "PUT", PREFIX + "/words/" + wordId + "/audio",
                        Map.of("draftId", draft, "expectedRevisionNo", 1,
                                "items", List.of(Map.of("assetId", audio2, "reading", "hǎo", "locale", "cmn", "isDefault", true))))
        ));
        assertThat(twoAudio.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(200, 409);

        // 2. Concurrent PATCH /words/{id} (changing pinyin) + PUT /words/{id}/audio on rev 2 -> 200 + 409
        List<MvcResult> editVsAudio = runConcurrent(List.of(
                jsonReq(adminA, "PATCH", PREFIX + "/words/" + wordId,
                        Map.of("draftId", draft, "expectedRevisionNo", 2, "hanzi", "好", "pinyin", "hào", "meaningVi", "Thích")),
                jsonReq(adminB, "PUT", PREFIX + "/words/" + wordId + "/audio",
                        Map.of("draftId", draft, "expectedRevisionNo", 2,
                                "items", List.of(Map.of("assetId", audio2, "reading", "hǎo", "locale", "cmn", "isDefault", true))))
        ));
        assertThat(editVsAudio.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(200, 409);

        // 3. Concurrent archive asset + PUT /words/{id}/audio -> if archive commits first, audio MUST fail with 409
        UUID word2 = UUID.fromString(call(adminA, "POST", PREFIX + "/words",
                Map.of("draftId", draft, "hanzi", "你", "pinyin", "nǐ", "meaningVi", "Bạn"), 201).get("id").asText());
        UUID audio3 = approveAsset(adminA, uploadAsset(adminA, "MP3", "NATIVE", frames3()));
        List<MvcResult> archiveVsLink = runConcurrent(List.of(
                jsonReq(adminA, "POST", PREFIX + "/media/" + audio3 + "/archive",
                        Map.of("reason", "Archive race", "expectedRowVersion", 3)),
                jsonReq(adminB, "PUT", PREFIX + "/words/" + word2 + "/audio",
                        Map.of("draftId", draft, "expectedRevisionNo", 1,
                                "items", List.of(Map.of("assetId", audio3, "reading", "nǐ", "locale", "cmn", "isDefault", true))))
        ));
        assertThat(archiveVsLink.get(0).getResponse().getStatus()).isEqualTo(200);
        assertThat(archiveVsLink.get(1).getResponse().getStatus()).isIn(200, 409);

        // 4. Concurrent PUT /words/{id}/audio + POST /words/{id}/restore on same rev -> 200 + 409
        UUID audio4 = approveAsset(adminA, uploadAsset(adminA, "MP3", "NATIVE", frames4()));
        UUID word3 = UUID.fromString(call(adminA, "POST", PREFIX + "/words",
                Map.of("draftId", draft, "hanzi", "他", "pinyin", "tā", "meaningVi", "Anh ấy"), 201).get("id").asText());
        call(adminA, "PATCH", PREFIX + "/words/" + word3,
                Map.of("draftId", draft, "expectedRevisionNo", 1, "hanzi", "他", "pinyin", "tā", "meaningVi", "Anh ta"), 200);
        List<MvcResult> audioVsRestore = runConcurrent(List.of(
                jsonReq(adminA, "PUT", PREFIX + "/words/" + word3 + "/audio",
                        Map.of("draftId", draft, "expectedRevisionNo", 2,
                                "items", List.of(Map.of("assetId", audio4, "reading", "tā", "locale", "cmn", "isDefault", true)))),
                jsonReq(adminB, "POST", PREFIX + "/words/" + word3 + "/restore",
                        Map.of("draftId", draft, "revisionNo", 1, "expectedRevisionNo", 2, "reason", "Restore race"))
        ));
        assertThat(audioVsRestore.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsExactlyInAnyOrder(200, 409);

        // 5. Concurrent PATCH /characters/{id} + PUT /words/{id}/characters -> both succeed without deadlock
        var ch = call(adminA, "POST", PREFIX + "/characters",
                Map.of("hanzi", "他", "readings", List.of(Map.of("pinyin", "tā", "meaningVi", "Anh ấy")), "meaningVi", "Anh ấy"), 201);
        String charId = ch.get("id").asText();
        List<MvcResult> charVsLink = runConcurrent(List.of(
                jsonReq(adminA, "PATCH", PREFIX + "/characters/" + charId,
                        Map.of("expectedRevisionNo", 1, "readings", List.of(Map.of("pinyin", "tā", "meaningVi", "Updated")), "meaningVi", "Updated")),
                jsonReq(adminB, "PUT", PREFIX + "/words/" + word3 + "/characters",
                        Map.of("draftId", draft, "expectedRevisionNo", 3,
                                "characters", List.of(Map.of("characterId", charId, "position", 0, "reading", "tā"))))
        ));
        assertThat(charVsLink.stream().map(r -> r.getResponse().getStatus()).toList())
                .containsOnly(200);
    }

    private List<MvcResult> runConcurrent(List<MockHttpServletRequestBuilder> requests) throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(requests.size())) {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (var req : requests) {
                Callable<MvcResult> task = () -> {
                    start.await();
                    return mvc.perform(req).andReturn();
                };
                futures.add(executor.submit(task));
            }
            start.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (var f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private MockHttpServletRequestBuilder jsonReq(String token, String method, String path, Object body) throws Exception {
        return MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(path))
                .header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .content(json.writeValueAsBytes(body));
    }

    private JsonNode call(String token, String method, String path, Object body, int expected) throws Exception {
        String resp = mvc.perform(jsonReq(token, method, path, body))
                .andExpect(status().is(expected))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return resp.isBlank() ? null : json.readTree(resp);
    }

    private UUID initAndStage(String token, String format, String sourceType, byte[] bytes, String ref) throws Exception {
        String initResp = mvc.perform(post(PREFIX + "/media/uploads")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(json.writeValueAsBytes(decl(format, sourceType, bytes, ref))))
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
        return id;
    }

    private UUID uploadAsset(String token, String format, String sourceType, byte[] bytes) throws Exception {
        UUID id = initAndStage(token, format, sourceType, bytes, "conc-" + UUID.randomUUID());
        String comp = mvc.perform(post(PREFIX + "/media/uploads/" + id + "/complete")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(json.readTree(comp).get("assetId").asText());
    }

    private UUID approveAsset(String token, UUID assetId) throws Exception {
        call(token, "POST", PREFIX + "/media/" + assetId + "/review",
                Map.of("decision", "APPROVED", "reason", "QA", "expectedRowVersion", 1), 200);
        call(token, "POST", PREFIX + "/media/" + assetId + "/rights",
                Map.of("decision", "CLEARED", "reason", "QA", "expectedRowVersion", 2), 200);
        return assetId;
    }

    private static Map<String, Object> decl(String format, String sourceType, byte[] bytes, String ref) throws Exception {
        return Map.of(
                "format", format,
                "sizeBytes", bytes.length,
                "sha256", sha(bytes),
                "sourceType", sourceType,
                "provider", "conc-qa",
                "sourceReference", ref,
                "licenseReference", "internal-qa",
                "provenance", Map.of()
        );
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

    private static byte[] frames() {
        byte[] f = new byte[834];
        for (int off : new int[]{0, 417}) {
            f[off] = (byte) 0xff;
            f[off + 1] = (byte) 0xfb;
            f[off + 2] = (byte) 0x90;
        }
        return f;
    }

    private static byte[] frames2() {
        byte[] f = frames();
        f[10] = 1;
        return f;
    }

    private static byte[] frames3() {
        byte[] f = frames();
        f[10] = 2;
        return f;
    }

    private static byte[] frames4() {
        byte[] f = frames();
        f[10] = 3;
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
            return Files.createTempDirectory("laoban-qa-conc-");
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
