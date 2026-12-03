package com.laoban.media.qa;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
class MediaSecurityAuditTest {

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

    record Account(UUID id, String token) {}

    @Test
    void enforcesRbacAcrossAll16EndpointsAndHandlesDemotedSuspendedAndTamperedJwt() throws Exception {
        Account adminA = account("ADMIN");
        Account adminB = account("ADMIN");
        Account user = account("USER");
        Account demoted = account("ADMIN");
        Account suspended = account("ADMIN");

        // Prepare upload and asset for ADMIN A
        byte[] png = png(0x101010);
        UUID uploadId = initUpload(adminA.token(), png);
        mvc.perform(put("/api/v1/admin/media/uploads/" + uploadId + "/content")
                .header("Authorization", "Bearer " + adminA.token())
                .contentType("application/octet-stream")
                .content(png))
                .andExpect(status().isOk());
        String completed = mvc.perform(post("/api/v1/admin/media/uploads/" + uploadId + "/complete")
                .header("Authorization", "Bearer " + adminA.token()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID assetId = UUID.fromString(json.readTree(completed).get("assetId").asText());

        // Demote and suspend accounts in DB AFTER issuing valid ADMIN JWTs
        jdbc.update("UPDATE identity_users SET role='USER' WHERE id=?", demoted.id());
        jdbc.update("UPDATE identity_users SET status='SUSPENDED' WHERE id=?", suspended.id());

        UUID rand = UUID.randomUUID();
        List<EndpointCall> endpoints = List.of(
                new EndpointCall("POST", "/api/v1/admin/media/uploads", Map.of(), UUID.randomUUID().toString(), false),
                new EndpointCall("GET", "/api/v1/admin/media/uploads/" + uploadId, null, null, false),
                new EndpointCall("PUT", "/api/v1/admin/media/uploads/" + uploadId + "/content", new byte[]{1}, null, true),
                new EndpointCall("POST", "/api/v1/admin/media/uploads/" + uploadId + "/complete", null, null, false),
                new EndpointCall("GET", "/api/v1/admin/media", null, null, false),
                new EndpointCall("GET", "/api/v1/admin/media/" + assetId, null, null, false),
                new EndpointCall("GET", "/api/v1/admin/media/" + assetId + "/preview", null, null, false),
                new EndpointCall("GET", "/api/v1/admin/media/" + assetId + "/references", null, null, false),
                new EndpointCall("POST", "/api/v1/admin/media/" + assetId + "/review", Map.of("decision", "APPROVED", "reason", "ok", "expectedRowVersion", 1), null, false),
                new EndpointCall("POST", "/api/v1/admin/media/" + assetId + "/rights", Map.of("decision", "CLEARED", "reason", "ok", "expectedRowVersion", 1), null, false),
                new EndpointCall("POST", "/api/v1/admin/media/" + assetId + "/archive", Map.of("reason", "ok", "expectedRowVersion", 1), null, false),
                new EndpointCall("PUT", "/api/v1/admin/words/" + rand + "/audio", Map.of("draftId", rand, "expectedRevisionNo", 1, "items", List.of()), null, false),
                new EndpointCall("PUT", "/api/v1/admin/words/" + rand + "/images", Map.of("draftId", rand, "expectedRevisionNo", 1, "items", List.of()), null, false),
                new EndpointCall("PUT", "/api/v1/admin/characters/" + rand + "/audio", Map.of("expectedRevisionNo", 1, "items", List.of()), null, false),
                new EndpointCall("PUT", "/api/v1/admin/characters/" + rand + "/stroke-data", Map.of("expectedRevisionNo", 1, "items", List.of()), null, false),
                new EndpointCall("GET", "/api/v1/admin/words/" + rand + "/media?draftId=" + rand, null, null, false),
                new EndpointCall("GET", "/api/v1/admin/characters/" + rand + "/media", null, null, false),
                new EndpointCall("GET", "/api/v1/admin/levels/" + rand + "/media-coverage?draftId=" + rand, null, null, false)
        );

        String tamperedJwt = adminA.token().substring(0, adminA.token().length() - 4) + "xxxx";
        for (EndpointCall ep : endpoints) {
            // Guest -> 401
            perform(ep, null).andExpect(status().isUnauthorized());
            // Tampered JWT -> 401
            perform(ep, tamperedJwt).andExpect(status().isUnauthorized());
            // USER -> 403
            perform(ep, user.token()).andExpect(status().isForbidden());
            // Demoted ADMIN -> 401 or 403 (cannot perform operation)
            int demotedStatus = perform(ep, demoted.token()).andReturn().getResponse().getStatus();
            assertThat(demotedStatus).isIn(401, 403);
            // Suspended ADMIN -> 401 or 403
            int suspendedStatus = perform(ep, suspended.token()).andReturn().getResponse().getStatus();
            assertThat(suspendedStatus).isIn(401, 403);
        }

        // IDOR check: ADMIN B cannot read, stage, or complete ADMIN A's upload -> 404
        mvc.perform(get("/api/v1/admin/media/uploads/" + uploadId)
                .header("Authorization", "Bearer " + adminB.token()))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/admin/media/uploads/" + uploadId + "/content")
                .header("Authorization", "Bearer " + adminB.token())
                .contentType("application/octet-stream")
                .content(png))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/admin/media/uploads/" + uploadId + "/complete")
                .header("Authorization", "Bearer " + adminB.token()))
                .andExpect(status().isNotFound());

        // ADMIN B CAN read and preview ADMIN A's asset (ADMIN-wide asset management)
        mvc.perform(get("/api/v1/admin/media/" + assetId)
                .header("Authorization", "Bearer " + adminB.token()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/media/" + assetId + "/preview")
                .header("Authorization", "Bearer " + adminB.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Type", "image/png"));

        // SQL Injection probe on sha256 filter -> rejected cleanly (400) without exposing SQL
        String sqliResp = mvc.perform(get("/api/v1/admin/media?sha256=' OR 1=1--")
                .header("Authorization", "Bearer " + adminA.token()))
                .andExpect(status().isBadRequest())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(sqliResp).doesNotContain("SELECT").doesNotContain("jdbc");
    }

    private org.springframework.test.web.servlet.ResultActions perform(EndpointCall ep, String token) throws Exception {
        var req = MockMvcRequestBuilders.request(HttpMethod.valueOf(ep.method()), URI.create(ep.path()));
        if (token != null) {
            req.header("Authorization", "Bearer " + token);
        }
        if (ep.idempotencyKey() != null) {
            req.header("Idempotency-Key", ep.idempotencyKey());
        }
        if (ep.binary()) {
            req.contentType("application/octet-stream").content((byte[]) ep.body());
        } else if (ep.body() != null) {
            req.contentType("application/json").content(json.writeValueAsBytes(ep.body()));
        }
        return mvc.perform(req);
    }

    private record EndpointCall(String method, String path, Object body, String idempotencyKey, boolean binary) {}

    private UUID initUpload(String token, byte[] bytes) throws Exception {
        var decl = Map.of(
                "format", "PNG",
                "sizeBytes", bytes.length,
                "sha256", sha(bytes),
                "sourceType", "MANUAL",
                "provider", "sec-qa",
                "sourceReference", "sec-ref-" + UUID.randomUUID(),
                "licenseReference", "internal-qa",
                "provenance", Map.of()
        );
        String resp = mvc.perform(post("/api/v1/admin/media/uploads")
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

    private Account account(String role) throws Exception {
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
        return new Account(id, json.readTree(resp).get("accessToken").asText());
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
            return Files.createTempDirectory("laoban-qa-sec-");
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
