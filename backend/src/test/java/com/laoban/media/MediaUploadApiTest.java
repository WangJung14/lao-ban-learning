package com.laoban.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = {"identity.enabled=true", "media.storage.enabled=true",
    "identity.otp-secret=synthetic-test-key-not-for-production-123",
    "identity.jwt-secret=synthetic-jwt-key-distinct-from-otp-456"})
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
    @MockitoSpyBean JdbcMediaRepository repository;

    @Test
    void uploadRequiresOwnerAndAdminAndIsIdempotent() throws Exception {
        String admin = token("ADMIN");
        String other = token("ADMIN");
        String user = token("USER");
        byte[] png = png(0x123456);
        var declaration = declaration(png, "first-fixture");
        UUID key = UUID.randomUUID();
        mvc.perform(post(ROUTE).header("Idempotency-Key", key).contentType("application/json")
            .content(json.writeValueAsBytes(declaration))).andExpect(status().isUnauthorized());
        init(user, key, declaration, 403);
        JsonNode initialized = init(admin, key, declaration, 201);
        UUID id = UUID.fromString(initialized.get("id").asText());
        assertThat(initialized.get("status").asText()).isEqualTo("INITIATED");
        assertThat(init(admin,key,declaration,200).get("id").asText()).isEqualTo(id.toString());
        init(admin,key,declaration(png,"changed-fixture"),409);
        mvc.perform(get(ROUTE+"/"+id).header("Authorization","Bearer "+other)).andExpect(status().isNotFound());
        mvc.perform(get(ROUTE+"/"+id).header("Authorization","Bearer "+user)).andExpect(status().isForbidden());
        complete(admin,id,409);
        stage(other,id,png,404);
        byte[] bad = png.clone();
        bad[bad.length-1] ^= 1;
        stage(admin,id,bad,422);
        assertThat(repository.upload(id,false).orElseThrow().status().name()).isEqualTo("INITIATED");
        mvc.perform(put(ROUTE+"/"+id+"/content").header("Authorization","Bearer "+admin)
            .contentType("text/plain").content("invalid")).andExpect(status().isUnsupportedMediaType());
        stage(admin,id,new byte[5*1024*1024+1],413);
        assertThat(stage(admin,id,png,200).get("status").asText()).isEqualTo("UPLOADED");
        stage(admin,id,png,200);
        JsonNode completed = complete(admin,id,200);
        UUID asset = UUID.fromString(completed.get("assetId").asText());
        assertThat(completed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(complete(admin,id,200).get("assetId").asText()).isEqualTo(asset.toString());
        assertThat(stage(admin,id,png,200).get("assetId").asText()).isEqualTo(asset.toString());
        assertThat(repository.asset(asset,false).orElseThrow().state().linkable()).isFalse();
        Path stored = ROOT.resolve(new StorageKey(MediaFormat.PNG,sha(png)).relativePath());
        assertThat(Files.readAllBytes(stored)).containsExactly(png);
        assertThat(ROOT.resolve("staging").resolve(id.toString())).doesNotExist();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM content_audit_logs WHERE entity_id=? AND entity_type='MEDIA_UPLOAD'",
            Integer.class,id)).isEqualTo(3);
        UUID second = UUID.fromString(init(admin,UUID.randomUUID(),declaration(png,"second-fixture"),201).get("id").asText());
        stage(admin,second,png,200);
        UUID secondAsset = UUID.fromString(complete(admin,second,200).get("assetId").asText());
        assertThat(secondAsset).isNotEqualTo(asset);
        assertThat(repository.asset(secondAsset,false).orElseThrow().object().id())
            .isEqualTo(repository.asset(asset,false).orElseThrow().object().id());
    }

    @Test
    void failedDatabaseCompletionRetainsStagingAndRetryReusesFinalBytes() throws Exception {
        String admin = token("ADMIN");
        byte[] png = png(0x456789);
        UUID id = UUID.fromString(init(admin,UUID.randomUUID(),declaration(png,"recovery"),201).get("id").asText());
        stage(admin,id,png,200);
        var key = new StorageKey(MediaFormat.PNG,sha(png));
        doThrow(new MediaException(MediaException.Kind.UNAVAILABLE,"Synthetic database failure"))
            .doCallRealMethod().when(repository).complete(eq(id),any(UUID.class));
        complete(admin,id,503);
        assertThat(repository.upload(id,false).orElseThrow().status().name()).isEqualTo("UPLOADED");
        assertThat(repository.object(key)).isEmpty();
        assertThat(ROOT.resolve(key.relativePath())).exists();
        assertThat(ROOT.resolve("staging").resolve(id.toString()).resolve(key.relativePath())).exists();
        JsonNode completed = complete(admin,id,200);
        assertThat(completed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(Files.readAllBytes(ROOT.resolve(key.relativePath()))).containsExactly(png);
        assertThat(ROOT.resolve("staging").resolve(id.toString())).doesNotExist();
    }

    @Test
    void rejectsMatchingHashForInvalidFormatAndStrictDeclaration() throws Exception {
        String admin = token("ADMIN");
        byte[] bytes = "not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        UUID id = UUID.fromString(init(admin,UUID.randomUUID(),declaration(bytes,"bad-format"),201).get("id").asText());
        stage(admin,id,bytes,422);
        assertThat(ROOT.resolve("staging").resolve(id.toString())).doesNotExist();
        var extra = new java.util.HashMap<>(declaration(bytes,"unknown-field"));
        extra.put("path","../outside");
        init(admin,UUID.randomUUID(),extra,400);
    }

    private String token(String role) throws Exception {
        UUID id = UUID.randomUUID();
        String email = id+"@example.test";
        jdbc.update("INSERT INTO identity_users(id,email,password_hash,status,email_verified_at,role) VALUES (?,?,?,'ACTIVE',now(),?)",
            id,email,new BCryptPasswordEncoder(12).encode("Strong-Test-123!"),role);
        var result = mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content(json.writeValueAsBytes(Map.of("email",email,"password","Strong-Test-123!"))))
            .andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(result.getContentAsString()).get("accessToken").asText();
    }

    private JsonNode init(String token, UUID key, Object declaration, int code) throws Exception {
        return json.readTree(mvc.perform(post(ROUTE).header("Authorization","Bearer "+token)
            .header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsBytes(declaration)))
            .andExpect(status().is(code)).andReturn().getResponse().getContentAsString());
    }

    private JsonNode stage(String token, UUID id, byte[] bytes, int code) throws Exception {
        return json.readTree(mvc.perform(put(ROUTE+"/"+id+"/content").header("Authorization","Bearer "+token)
            .contentType("application/octet-stream").content(bytes))
            .andExpect(status().is(code)).andReturn().getResponse().getContentAsString());
    }

    private JsonNode complete(String token, UUID id, int code) throws Exception {
        return json.readTree(mvc.perform(post(ROUTE+"/"+id+"/complete").header("Authorization","Bearer "+token))
            .andExpect(status().is(code)).andReturn().getResponse().getContentAsString());
    }

    private static Map<String,Object> declaration(byte[] bytes,String reference) throws Exception {
        return Map.of("format","PNG","sizeBytes",bytes.length,"sha256",sha(bytes),
            "sourceType","MANUAL","provider","synthetic","sourceReference",reference,
            "licenseReference","internal-fixture","provenance",Map.of());
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static byte[] png(int rgb) throws Exception {
        var image = new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB);
        image.setRGB(0,0,rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image,"png",out);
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
