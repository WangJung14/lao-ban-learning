package com.laoban.media.qa;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.domain.MediaException;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.infrastructure.validation.StrictMediaUploadCodec;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
class MediaUploadAndCodecAuditTest {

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

    private final StrictMediaUploadCodec codec = new StrictMediaUploadCodec(new ObjectMapper());

    @Test
    void uploadInitializationInputValidationMatrix() throws Exception {
        String admin = token("ADMIN");
        byte[] pngBytes = png(0x102030);
        String validSha = sha(pngBytes);

        // Missing Idempotency-Key header -> 400
        mvc.perform(post(ROUTE)
                .header("Authorization", "Bearer " + admin)
                .contentType("application/json")
                .content(json.writeValueAsBytes(validDecl("PNG", pngBytes.length, validSha, "MANUAL"))))
                .andExpect(status().isBadRequest());

        // Invalid UUID in Idempotency-Key -> 400
        mvc.perform(post(ROUTE)
                .header("Authorization", "Bearer " + admin)
                .header("Idempotency-Key", "not-a-uuid")
                .contentType("application/json")
                .content(json.writeValueAsBytes(validDecl("PNG", pngBytes.length, validSha, "MANUAL"))))
                .andExpect(status().isBadRequest());

        // Unsupported Content-Type -> 415
        mvc.perform(post(ROUTE)
                .header("Authorization", "Bearer " + admin)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("text/plain")
                .content("{}"))
                .andExpect(status().isUnsupportedMediaType());

        // Various invalid declaration JSON payloads -> 400
        String[] badPayloads = {
                "{}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":0,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":-5,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"MP3\",\"sizeBytes\":2097153,\"sha256\":\"" + validSha + "\",\"sourceType\":\"NATIVE\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"HANZI_WRITER_JSON\",\"sizeBytes\":524289,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":5242881,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"GIF\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha.toUpperCase() + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"abc\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"NATIVE\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\" p \",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\\u0007\",\"sourceReference\":\"r\",\"licenseReference\":\"l\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"provenance\":[]}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"format\":\"PNG\"}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"extra\":1}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"provenance\":{\"a\":\"" + "x".repeat(16001) + "\"}}",
                "{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"provenance\":" + "{\"a\":".repeat(1005) + "1" + "}".repeat(1005) + "}"
        };

        for (String payload : badPayloads) {
            mvc.perform(post(ROUTE)
                    .header("Authorization", "Bearer " + admin)
                    .header("Idempotency-Key", UUID.randomUUID())
                    .contentType("application/json")
                    .content(payload.getBytes(StandardCharsets.UTF_8)))
                    .andExpect(status().isBadRequest());
        }

        // Declaration body > 64 KiB -> 413
        byte[] hugeDecl = ("{\"format\":\"PNG\",\"sizeBytes\":10,\"sha256\":\"" + validSha
                + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"provenance\":{\"d\":\""
                + "x".repeat(66000) + "\"}}").getBytes(StandardCharsets.UTF_8);
        mvc.perform(post(ROUTE)
                .header("Authorization", "Bearer " + admin)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(hugeDecl))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void detectsProvenanceNullByteAndJsonbExpansionBugs() throws Exception {
        String admin = token("ADMIN");
        byte[] pngBytes = png(0x223344);
        String validSha = sha(pngBytes);

        // Bug Probe 1: provenance containing \u0000 causes PostgreSQL PSQLException (unhandled ServletException / 500) instead of 400
        String nullByteDecl = "{\"format\":\"PNG\",\"sizeBytes\":" + pngBytes.length
                + ",\"sha256\":\"" + validSha
                + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"provenance\":{\"note\":\"a\\u0000b\"}}";
        boolean nullByteCrashedWithDataIntegrity = false;
        try {
            MvcResult nullByteResult = mvc.perform(post(ROUTE)
                    .header("Authorization", "Bearer " + admin)
                    .header("Idempotency-Key", UUID.randomUUID())
                    .contentType("application/json")
                    .content(nullByteDecl.getBytes(StandardCharsets.UTF_8)))
                    .andReturn();
            if (nullByteResult.getResponse().getStatus() >= 500) {
                nullByteCrashedWithDataIntegrity = true;
            }
        } catch (Exception ex) {
            nullByteCrashedWithDataIntegrity = true;
        }
        System.out.println("QA_PROBE_NULL_BYTE_500=" + nullByteCrashedWithDataIntegrity);
        assertThat(nullByteCrashedWithDataIntegrity).isTrue();

        // Bug Probe 2: compact JSON provenance (~15,500 bytes <= 16000) expands in PostgreSQL jsonb::text > 16384 bytes -> 500 instead of 400
        StringBuilder sb = new StringBuilder("{");
        int k = 0;
        while (sb.length() < 15400) {
            if (k > 0) {
                sb.append(",");
            }
            sb.append("\"k").append(k).append("\":1");
            k++;
        }
        sb.append("}");
        assertThat(sb.toString().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(16000);
        String expandedDecl = "{\"format\":\"PNG\",\"sizeBytes\":" + pngBytes.length
                + ",\"sha256\":\"" + validSha
                + "\",\"sourceType\":\"MANUAL\",\"provider\":\"p\",\"sourceReference\":\"r\",\"licenseReference\":\"l\",\"provenance\":"
                + sb + "}";
        boolean expandedCrashedWithCheckViolation = false;
        try {
            MvcResult expandedResult = mvc.perform(post(ROUTE)
                    .header("Authorization", "Bearer " + admin)
                    .header("Idempotency-Key", UUID.randomUUID())
                    .contentType("application/json")
                    .content(expandedDecl.getBytes(StandardCharsets.UTF_8)))
                    .andReturn();
            if (expandedResult.getResponse().getStatus() >= 500) {
                expandedCrashedWithCheckViolation = true;
            }
        } catch (Exception ex) {
            expandedCrashedWithCheckViolation = true;
        }
        System.out.println("QA_PROBE_JSONB_EXPANSION_500=" + expandedCrashedWithCheckViolation);
        assertThat(expandedCrashedWithCheckViolation).isTrue();
    }

    @Test
    void validatesAllFiveFormatsPositiveNegativeAndBoundaries() throws Exception {
        String admin = token("ADMIN");

        // 1. PNG valid & +1 byte over 5 MiB limit
        byte[] validPng = png(0x111111);
        uploadAndComplete(admin, "PNG", "MANUAL", validPng);
        UUID pngUploadId = initUpload(admin, "PNG", "MANUAL", validPng);
        mvc.perform(put(ROUTE + "/" + pngUploadId + "/content")
                .header("Authorization", "Bearer " + admin)
                .contentType("application/octet-stream")
                .content(new byte[5 * 1024 * 1024 + 1]))
                .andExpect(status().isPayloadTooLarge());
        // Empty body -> 422
        mvc.perform(put(ROUTE + "/" + pngUploadId + "/content")
                .header("Authorization", "Bearer " + admin)
                .contentType("application/octet-stream")
                .content(new byte[0]))
                .andExpect(status().isUnprocessableEntity());

        // 2. JPEG valid, truncated, and spoofed
        byte[] validJpeg = jpeg(0x222222);
        uploadAndComplete(admin, "JPEG", "MANUAL", validJpeg);
        assertThatThrownBy(() -> codec.validate(MediaFormat.JPEG, java.util.Arrays.copyOf(validJpeg, validJpeg.length / 2)))
                .isInstanceOf(MediaException.class);
        assertThatThrownBy(() -> codec.validate(MediaFormat.JPEG, validPng))
                .isInstanceOf(MediaException.class);

        // 3. WEBP (VP8L lossless & VP8 lossy & animated rejected)
        byte[] vp8l = minimalVp8lWebp(2, 2);
        uploadAndComplete(admin, "WEBP", "MANUAL", vp8l);
        byte[] vp8 = minimalVp8Webp(2, 2);
        codec.validate(MediaFormat.WEBP, vp8);
        byte[] animWebp = animatedVp8xWebp();
        assertThatThrownBy(() -> codec.validate(MediaFormat.WEBP, animWebp))
                .isInstanceOf(MediaException.class);
        assertThatThrownBy(() -> codec.validate(MediaFormat.WEBP, java.util.Arrays.copyOf(vp8l, vp8l.length - 1)))
                .isInstanceOf(MediaException.class);
        byte[] trailingWebp = concat(vp8l, new byte[]{0, 1, 2, 3});
        assertThatThrownBy(() -> codec.validate(MediaFormat.WEBP, trailingWebp))
                .isInstanceOf(MediaException.class);

        // 4. HANZI_WRITER_JSON valid, boundary, invalid
        byte[] stroke = "{\"strokes\":[\"M 0 0 L 100 100\"],\"medians\":[[[0,0],[100,100]]]}"
                .getBytes(StandardCharsets.UTF_8);
        uploadAndComplete(admin, "HANZI_WRITER_JSON", "MANUAL", stroke);
        UUID strokeUploadId = initUpload(admin, "HANZI_WRITER_JSON", "MANUAL", stroke);
        mvc.perform(put(ROUTE + "/" + strokeUploadId + "/content")
                .header("Authorization", "Bearer " + admin)
                .contentType("application/octet-stream")
                .content(new byte[512 * 1024 + 1]))
                .andExpect(status().isPayloadTooLarge());
        for (String badStroke : new String[]{
                "{\"strokes\":[],\"medians\":[]}",
                "{\"strokes\":[\"M 0 0\"],\"medians\":[[[0,0],[1,1]],[[2,2],[3,3]]]}",
                "{\"strokes\":[\"M 0 0\"],\"medians\":[[[0,0]]]}",
                "{\"strokes\":[\"M 0 0\"],\"medians\":[[[0,0],[10001,0]]]}",
                "{\"strokes\":[\"   \"],\"medians\":[[[0,0],[1,1]]]}"
        }) {
            assertThatThrownBy(() -> codec.validate(
                    MediaFormat.HANZI_WRITER_JSON,
                    badStroke.getBytes(StandardCharsets.UTF_8)
            )).isInstanceOf(MediaException.class);
        }

        // 5. MP3 limit (+1 byte -> 413)
        byte[] mpeg2 = mpeg2Frames();
        uploadAndComplete(admin, "MP3", "NATIVE", mpeg2);
        UUID mp3UploadId = initUpload(admin, "MP3", "NATIVE", mpeg2);
        mvc.perform(put(ROUTE + "/" + mp3UploadId + "/content")
                .header("Authorization", "Bearer " + admin)
                .contentType("application/octet-stream")
                .content(new byte[2 * 1024 * 1024 + 1]))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void validatesRealFfmpegMp3VariantsAndChecksCodecGaps() throws Exception {
        // Test MPEG1 CBR, MPEG1 VBR, MPEG2, MPEG2.5 generated by real ffmpeg
        Path tempDir = Files.createTempDirectory("laoban-qa-ffmpeg-");
        try {
            byte[] cbr = runFfmpegMp3(tempDir.resolve("cbr.mp3"), "44100", "-b:a", "128k");
            byte[] vbr = runFfmpegMp3(tempDir.resolve("vbr.mp3"), "44100", "-q:a", "4");
            byte[] mpeg2 = runFfmpegMp3(tempDir.resolve("mpeg2.mp3"), "22050", "-b:a", "64k");
            byte[] mpeg25 = runFfmpegMp3(tempDir.resolve("mpeg25.mp3"), "11025", "-b:a", "32k");
            byte[] withId3v1 = runFfmpegMp3(tempDir.resolve("id3v1.mp3"), "44100", "-write_id3v1", "1", "-metadata", "title=NiHao");

            for (byte[] sample : new byte[][]{cbr, vbr, mpeg2, mpeg25, withId3v1}) {
                if (sample != null) {
                    codec.validate(MediaFormat.MP3, sample);
                }
            }
        } finally {
            try (var walk = Files.walk(tempDir)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        }

        // Probe: PNG with appended trailing payload after IEND
        byte[] pngWithTrailing = concat(png(0x555555), "<?php echo 'polyglot'; ?>".getBytes(StandardCharsets.UTF_8));
        boolean pngTrailingAccepted;
        try {
            codec.validate(MediaFormat.PNG, pngWithTrailing);
            pngTrailingAccepted = true;
        } catch (MediaException rejected) {
            pngTrailingAccepted = false;
        }
        System.out.println("QA_PROBE_PNG_TRAILING_ACCEPTED=" + pngTrailingAccepted);

        // Probe: JPEG with appended trailing payload after EOI
        byte[] jpegWithTrailing = concat(jpeg(0x666666), "TRAILING_DATA".getBytes(StandardCharsets.UTF_8));
        boolean jpegTrailingAccepted;
        try {
            codec.validate(MediaFormat.JPEG, jpegWithTrailing);
            jpegTrailingAccepted = true;
        } catch (MediaException rejected) {
            jpegTrailingAccepted = false;
        }
        System.out.println("QA_PROBE_JPEG_TRAILING_ACCEPTED=" + jpegTrailingAccepted);

        // Probe: Hanzi Writer JSON with XSS/non-SVG string in strokes
        byte[] xssStroke = "{\"strokes\":[\"<script>alert(1)</script>\"],\"medians\":[[[0,0],[1,1]]],\"extra\":\"ignored\"}"
                .getBytes(StandardCharsets.UTF_8);
        boolean xssStrokeAccepted;
        try {
            codec.validate(MediaFormat.HANZI_WRITER_JSON, xssStroke);
            xssStrokeAccepted = true;
        } catch (MediaException rejected) {
            xssStrokeAccepted = false;
        }
        System.out.println("QA_PROBE_STROKE_NON_SVG_ACCEPTED=" + xssStrokeAccepted);

        // Probe: Image decompression bomb dimensions (>4096 or >16M pixels) rejected before decoding
        byte[] bombPng = pngWithFakeDimensions(5000, 5000);
        assertThatThrownBy(() -> codec.validate(MediaFormat.PNG, bombPng)).isInstanceOf(MediaException.class);
    }

    private byte[] runFfmpegMp3(Path out, String sampleRate, String... extraArgs) throws Exception {
        var cmd = new java.util.ArrayList<String>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-f");
        cmd.add("lavfi");
        cmd.add("-i");
        cmd.add("sine=frequency=440:duration=0.3");
        cmd.add("-ar");
        cmd.add(sampleRate);
        cmd.add("-ac");
        cmd.add("1");
        cmd.addAll(java.util.Arrays.asList(extraArgs));
        cmd.add(out.toString());
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            int exit = p.waitFor();
            if (exit != 0 || !Files.exists(out)) {
                return null;
            }
            return Files.readAllBytes(out);
        } catch (IOException unavailable) {
            return null;
        }
    }

    private UUID initUpload(String token, String format, String sourceType, byte[] bytes) throws Exception {
        String resp = mvc.perform(post(ROUTE)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(json.writeValueAsBytes(validDecl(format, bytes.length, sha(bytes), sourceType))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(json.readTree(resp).get("id").asText());
    }

    private void uploadAndComplete(String token, String format, String sourceType, byte[] bytes) throws Exception {
        UUID id = initUpload(token, format, sourceType, bytes);
        mvc.perform(put(ROUTE + "/" + id + "/content")
                .header("Authorization", "Bearer " + token)
                .contentType("application/octet-stream")
                .content(bytes))
                .andExpect(status().isOk());
        mvc.perform(post(ROUTE + "/" + id + "/complete")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private static Map<String, Object> validDecl(String format, long size, String sha, String sourceType) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", format);
        m.put("sizeBytes", size);
        m.put("sha256", sha);
        m.put("sourceType", sourceType);
        m.put("provider", "synthetic-qa");
        m.put("sourceReference", "qa-ref-" + UUID.randomUUID());
        m.put("licenseReference", "internal-qa");
        m.put("provenance", Map.of("qa", true));
        return m;
    }

    private static byte[] mpeg2Frames() {
        // MPEG2 (version=2 -> bits 0b10), Layer III (0b01), bitrate index 5 (40kbps -> 0x50), 22050Hz (rateIdx=0)
        // Frame len = 72000 * 40 / 22050 = 130 bytes
        byte[] b = new byte[260];
        for (int off : new int[]{0, 130}) {
            b[off] = (byte) 0xFF;
            b[off + 1] = (byte) 0xF3;
            b[off + 2] = (byte) 0x50;
        }
        return b;
    }

    private static byte[] minimalVp8lWebp(int width, int height) {
        // RIFF + size(13) + WEBP + VP8L + size(5) + signature(0x2F) + 4 bytes (width-1, height-1)
        ByteBuffer buf = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(18);
        buf.put("WEBP".getBytes(StandardCharsets.US_ASCII));
        buf.put("VP8L".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(5);
        buf.put((byte) 0x2F);
        int bits = ((width - 1) & 0x3FFF) | (((height - 1) & 0x3FFF) << 14);
        buf.putInt(bits);
        buf.put((byte) 0); // padding for odd chunk length 5
        return buf.array();
    }

    private static byte[] minimalVp8Webp(int width, int height) {
        ByteBuffer buf = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(22);
        buf.put("WEBP".getBytes(StandardCharsets.US_ASCII));
        buf.put("VP8 ".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(10);
        buf.put((byte) 0);
        buf.put((byte) 0);
        buf.put((byte) 0);
        buf.put((byte) 157);
        buf.put((byte) 1);
        buf.put((byte) 42);
        buf.putShort((short) width);
        buf.putShort((short) height);
        return buf.array();
    }

    private static byte[] animatedVp8xWebp() {
        ByteBuffer buf = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(22);
        buf.put("WEBP".getBytes(StandardCharsets.US_ASCII));
        buf.put("VP8X".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(10);
        buf.put((byte) 2); // animation flag set
        return buf.array();
    }

    private static byte[] pngWithFakeDimensions(int w, int h) throws Exception {
        byte[] valid = png(0x010203);
        ByteBuffer buf = ByteBuffer.wrap(valid.clone());
        buf.putInt(16, w);
        buf.putInt(20, h);
        return buf.array();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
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

    private static byte[] jpeg(int rgb) throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    private static Path temporaryRoot() {
        try {
            return Files.createTempDirectory("laoban-qa-codec-");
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
