package com.laoban.media.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.audit.infrastructure.persistence.JdbcAuditRepository;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.infrastructure.persistence.JdbcMediaRepository;
import com.laoban.media.infrastructure.storage.LocalMediaStaging;
import com.laoban.media.infrastructure.storage.LocalMediaStorage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
class MediaStorageRecoveryAuditTest {

    private static final String ROUTE = "/api/v1/admin/media/uploads";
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

    @MockitoSpyBean
    JdbcMediaRepository repository;

    @MockitoSpyBean
    JdbcAuditRepository audit;

    @Test
    void rejectsPathTraversalAndNonRegularDirectories(@TempDir Path temp) throws Exception {
        assertThatThrownBy(() -> new StorageKey(MediaFormat.PNG, "../" + "a".repeat(61)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StorageKey(MediaFormat.PNG, "/etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class);

        byte[] content = "synthetic-content".getBytes(StandardCharsets.UTF_8);
        String sha = sha(content);
        StorageKey key = new StorageKey(MediaFormat.MP3, sha);

        // Root is a regular file instead of directory -> fail closed
        Path fileAsRoot = temp.resolve("not-a-dir");
        Files.writeString(fileAsRoot, "occupant");
        var badStorage = new LocalMediaStorage(fileAsRoot);
        assertThatThrownBy(() -> badStorage.store(key, content.length, new ByteArrayInputStream(content)))
                .isInstanceOf(IOException.class);

        // Staging parent/root is a regular file -> fail closed
        var badStaging = new LocalMediaStaging(fileAsRoot);
        assertThatThrownBy(() -> badStaging.store(
                UUID.randomUUID(),
                new com.laoban.media.domain.StoredObject(key, content.length),
                content
        )).isInstanceOf(IOException.class);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void blocksWindowsJunctionInStorageOrStagingDirectory(@TempDir Path temp) throws Exception {
        Path outside = temp.resolve("outside");
        Files.createDirectories(outside);
        Path storageRoot = temp.resolve("storage-root");
        Files.createDirectories(storageRoot);
        Path junction = storageRoot.resolve("audio");
        Process process = new ProcessBuilder("cmd", "/c", "mklink", "/J", junction.toString(), outside.toString())
                .redirectErrorStream(true)
                .start();
        int exit = process.waitFor();
        org.junit.jupiter.api.Assumptions.assumeTrue(exit == 0, "NTFS junction creation unavailable");
        byte[] content = "junction-test".getBytes(StandardCharsets.UTF_8);
        StorageKey key = new StorageKey(MediaFormat.MP3, sha(content));
        var storage = new LocalMediaStorage(storageRoot);
        try {
            assertThatThrownBy(() -> storage.store(key, content.length, new ByteArrayInputStream(content)))
                .isInstanceOf(IOException.class);
            assertThat(outside.resolve(key.sha256().substring(0, 2))).doesNotExist();
            Path stagingJunction = storageRoot.resolve("staging");
            int stagingExit = new ProcessBuilder("cmd", "/c", "mklink", "/J",
                stagingJunction.toString(), outside.toString()).redirectErrorStream(true).start().waitFor();
            org.junit.jupiter.api.Assumptions.assumeTrue(stagingExit == 0, "Staging junction creation unavailable");
            try {
                var staging = new LocalMediaStaging(storageRoot);
                var object = new com.laoban.media.domain.StoredObject(key, content.length);
                UUID upload = UUID.randomUUID();
                assertThatThrownBy(() -> staging.store(upload, object, content)).isInstanceOf(IOException.class);
                assertThatThrownBy(() -> staging.open(upload, object)).isInstanceOf(IOException.class);
                assertThatThrownBy(() -> staging.discard(upload, object)).isInstanceOf(IOException.class);
                assertThat(outside.resolve(upload.toString())).doesNotExist();
            } finally {
                Files.deleteIfExists(stagingJunction);
            }
        } finally {
            Files.deleteIfExists(junction);
        }
    }

    @Test
    void recoveryAfterMissingStagingAuditFailureAndCorruptedFinalFile() throws Exception {
        String admin = token("ADMIN");
        byte[] png1 = png(0x112233);
        UUID upload1 = init(admin, png1, "missing-staging");
        stage(admin, upload1, png1, 200);

        // Simulate missing staging file on disk before complete
        StorageKey key1 = new StorageKey(MediaFormat.PNG, sha(png1));
        Path stagedFile = ROOT.resolve("staging").resolve(upload1.toString()).resolve(key1.relativePath());
        Files.deleteIfExists(stagedFile);

        var missingResp = complete(admin, upload1, 503);
        assertThat(missingResp.get("detail").asText()).doesNotContain(ROOT.toString());
        assertThat(repository.upload(upload1, false).orElseThrow().status().name()).isEqualTo("UPLOADED");

        // Recover by re-staging and completing
        stage(admin, upload1, png1, 200);
        UUID asset1 = UUID.fromString(complete(admin, upload1, 200).get("assetId").asText());
        assertThat(asset1).isNotNull();

        // Simulate corrupted finalized file after upload -> preview returns 503 without leaking path
        Path finalFile = ROOT.resolve(key1.relativePath());
        byte[] original = Files.readAllBytes(finalFile);
        Files.writeString(finalFile, "tampered-bytes");
        var previewErr = mvc.perform(get("/api/v1/admin/media/" + asset1 + "/preview")
                .header("Authorization", "Bearer " + admin))
                .andExpect(status().isServiceUnavailable())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(previewErr).doesNotContain(ROOT.toString());
        // Restore file for clean state
        Files.write(finalFile, original);

        // Simulate audit failure on complete -> DB transaction rolls back, final file retained, retry reuses it
        byte[] png2 = png(0x445566);
        UUID upload2 = init(admin, png2, "audit-failure");
        stage(admin, upload2, png2, 200);
        StorageKey key2 = new StorageKey(MediaFormat.PNG, sha(png2));
        doThrow(new RuntimeException("Synthetic audit failure"))
                .doCallRealMethod()
                .when(audit)
                .append(any(), any(), eq("MEDIA_UPLOAD_COMPLETED"), eq("MEDIA_UPLOAD"), eq(upload2), any(), any(), any(), any());

        assertThatThrownBy(() -> mvc.perform(post(ROUTE + "/" + upload2 + "/complete")
                .header("Authorization", "Bearer " + admin)))
                .isInstanceOf(Exception.class);
        assertThat(repository.upload(upload2, false).orElseThrow().status().name()).isEqualTo("UPLOADED");
        assertThat(repository.object(key2)).isEmpty();
        assertThat(ROOT.resolve(key2.relativePath())).exists();

        // Retry completes cleanly and reuses existing verified file without duplicate object/asset
        UUID asset2 = UUID.fromString(complete(admin, upload2, 200).get("assetId").asText());
        assertThat(asset2).isNotNull();
        assertThat(ROOT.resolve("staging").resolve(upload2.toString())).doesNotExist();
    }

    @Test
    void corruptedExistingFinalFileNeverOverwrittenOnNewUpload() throws Exception {
        String admin = token("ADMIN");
        byte[] png = png(0x998877);
        StorageKey key = new StorageKey(MediaFormat.PNG, sha(png));
        Path target = ROOT.resolve(key.relativePath());
        Files.createDirectories(target.getParent());
        Files.writeString(target, "corrupt-preexisting");

        UUID upload = init(admin, png, "corrupt-existing");
        stage(admin, upload, png, 200);
        var resp = complete(admin, upload, 503);
        assertThat(resp.get("detail").asText()).doesNotContain(ROOT.toString());
        assertThat(Files.readString(target)).isEqualTo("corrupt-preexisting");
    }

    @Test
    void expiredUploadCleanupRemovesStagingOnGet() throws Exception {
        String admin = token("ADMIN");
        UUID adminId = jdbc.queryForObject("SELECT id FROM identity_users ORDER BY created_at DESC LIMIT 1", UUID.class);
        byte[] png = png(0xabcdef);
        String shaHex = sha(png);
        UUID upload = UUID.randomUUID();
        String declJson = String.format(
                "{\"sourceType\":\"MANUAL\",\"provider\":\"synthetic\",\"sourceReference\":\"expiry-cleanup\",\"licenseReference\":\"internal-fixture\",\"provenance\":{}}"
        );
        jdbc.update(
                """
                INSERT INTO media_uploads(id, created_by, idempotency_key, declared_format,
                    declared_sha256, declared_size_bytes, expires_at, declaration)
                VALUES (?, ?, ?, 'PNG', ?, ?, clock_timestamp() + interval '2 seconds', CAST(? AS jsonb))
                """,
                upload, adminId, UUID.randomUUID(), shaHex, png.length, declJson
        );
        stage(admin, upload, png, 200);
        StorageKey key = new StorageKey(MediaFormat.PNG, shaHex);
        assertThat(ROOT.resolve("staging").resolve(upload.toString()).resolve(key.relativePath())).exists();

        jdbc.execute("SELECT pg_sleep(2.2)");

        // Attempting stage/complete after expiry returns 409
        mvc.perform(post(ROUTE + "/" + upload + "/complete").header("Authorization", "Bearer " + admin))
                .andExpect(status().isConflict());

        // GET marks EXPIRED and cleans staging after commit
        String body = mvc.perform(get(ROUTE + "/" + upload).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(json.readTree(body).get("status").asText()).isEqualTo("EXPIRED");
        assertThat(ROOT.resolve("staging").resolve(upload.toString())).doesNotExist();
    }

    @Test
    void maintenanceSweepsExpiredStagingButNeverFinalizedBytes() throws Exception {
        String admin = token("ADMIN");
        byte[] png = png(0x334477);
        UUID active = init(admin, png, "active-cleanup-fixture");
        stage(admin, active, png, 200);
        UUID completed = init(admin, png, "completed-cleanup-fixture");
        stage(admin, completed, png, 200);
        complete(admin, completed, 200);
        var key = new StorageKey(MediaFormat.PNG, sha(png));
        var storage = new LocalMediaStaging(ROOT);
        var object = new com.laoban.media.domain.StoredObject(key, png.length);
        // Recreate terminal staging to simulate post-commit cleanup failure.
        storage.store(completed, object, png);
        var cleanup = new com.laoban.media.application.service.MediaMaintenanceImpl(repository, storage,
            new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));
        cleanup.sweep();
        assertThat(ROOT.resolve("staging").resolve(completed.toString())).doesNotExist();
        assertThat(ROOT.resolve("staging").resolve(active.toString()).resolve(key.relativePath())).exists();
        assertThat(Files.readAllBytes(ROOT.resolve(key.relativePath()))).containsExactly(png);
        // Now make an explicitly terminal failed upload, then clean it.
        repository.fail(active, "SYNTHETIC_CLEANUP");
        cleanup.sweep();
        assertThat(ROOT.resolve("staging").resolve(active.toString())).doesNotExist();
        assertThat(Files.readAllBytes(ROOT.resolve(key.relativePath()))).containsExactly(png);
    }

    private UUID init(String token, byte[] bytes, String ref) throws Exception {
        var decl = Map.of(
                "format", "PNG",
                "sizeBytes", bytes.length,
                "sha256", sha(bytes),
                "sourceType", "MANUAL",
                "provider", "synthetic",
                "sourceReference", ref,
                "licenseReference", "internal-fixture",
                "provenance", Map.of()
        );
        String resp = mvc.perform(post(ROUTE)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(json.writeValueAsBytes(decl)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(json.readTree(resp).get("id").asText());
    }

    private JsonNode stage(String token, UUID id, byte[] bytes, int code) throws Exception {
        String resp = mvc.perform(put(ROUTE + "/" + id + "/content")
                .header("Authorization", "Bearer " + token)
                .contentType("application/octet-stream")
                .content(bytes))
                .andExpect(status().is(code))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return json.readTree(resp);
    }

    private JsonNode complete(String token, UUID id, int code) throws Exception {
        String resp = mvc.perform(post(ROUTE + "/" + id + "/complete")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().is(code))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return json.readTree(resp);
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

    private static byte[] png(int rgb) throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static Path temporaryRoot() {
        try {
            return Files.createTempDirectory("laoban-qa-storage-");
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
