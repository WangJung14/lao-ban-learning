package com.laoban.media;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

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

import javax.imageio.ImageIO;

/** Shared HTTP fixture helpers; each concrete test owns a database and storage root. */
abstract class MediaApiTestSupport {
    static final String ROUTE = "/api/v1/admin/media/uploads";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID uploadFixture(
            String admin, byte[] bytes, String format, String source, String reference)
            throws Exception {
        return uploadFixture(admin, bytes, format, source, reference, "龥");
    }

    UUID uploadFixture(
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

    void approve(String admin, UUID id) throws Exception {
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

    JsonNode call(String token, String method, String path, Object body, int code)
            throws Exception {
        var request =
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                                org.springframework.http.HttpMethod.valueOf(method),
                                java.net.URI.create(path))
                        .header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType("application/json").content(json.writeValueAsBytes(body));
        }
        return json.readTree(
                mvc.perform(request)
                        .andExpect(status().is(code))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    // Synthetic structural fixture, not an actual pronunciation recording.
    static byte[] frames() {
        byte[] frames = new byte[834];
        for (int offset : new int[] {0, 417}) {
            frames[offset] = (byte) 0xff;
            frames[offset + 1] = (byte) 0xfb;
            frames[offset + 2] = (byte) 0x90;
        }
        return frames;
    }

    String token(String role) throws Exception {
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

    JsonNode init(String token, UUID key, Object declaration, int code) throws Exception {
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

    JsonNode stage(String token, UUID id, byte[] bytes, int code) throws Exception {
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

    JsonNode complete(String token, UUID id, int code) throws Exception {
        return json.readTree(
                mvc.perform(
                                post(ROUTE + "/" + id + "/complete")
                                        .header("Authorization", "Bearer " + token))
                        .andExpect(status().is(code))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    static Map<String, Object> declaration(byte[] bytes, String reference)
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

    static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static byte[] png(int rgb) throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    static Path temporaryRoot() {
        try {
            return Files.createTempDirectory("laoban-media-api-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static void cleanupRoot(Path root) throws IOException {
        try (var files = Files.walk(root)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(file);
            }
        }
    }
}
