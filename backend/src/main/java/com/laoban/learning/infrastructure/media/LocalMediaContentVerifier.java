package com.laoban.learning.infrastructure.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.port.out.MediaContentVerifier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Fail-closed local media verifier (S1-TL-01). Reads actual bytes at media_objects.storage_key
 * under the configured storage root, verifies exact byte length and SHA-256 digest, and parses
 * HanziWriter JSON "strokes" arrays for STROKE_DATA assets. When storage root is unconfigured or
 * files are missing/corrupt, fails closed rather than trusting caller claims.
 */
@Component
public class LocalMediaContentVerifier implements MediaContentVerifier {
    private static final HexFormat HEX = HexFormat.of();
    private final Path storageRoot;
    private final ObjectMapper objectMapper;

    public LocalMediaContentVerifier(
            @Value("${laoban.media.storage-root:}") String storageRootPath,
            ObjectMapper objectMapper) {
        this.storageRoot =
                (storageRootPath == null || storageRootPath.isBlank())
                        ? null
                        : Path.of(storageRootPath).toAbsolutePath().normalize();
        this.objectMapper = objectMapper;
    }

    @Override
    public AudioVerificationResult verifyAudioBytes(
            UUID assetId, String storageKey, String expectedSha256, long expectedSizeBytes) {
        if (storageRoot == null) {
            return new AudioVerificationResult(
                    false, "", "STORAGE_ROOT_UNCONFIGURED_FAIL_CLOSED");
        }
        Path target = resolveSafe(storageKey);
        if (target == null || !Files.isRegularFile(target)) {
            return new AudioVerificationResult(false, "", "MEDIA_BYTES_MISSING");
        }
        try {
            byte[] bytes = Files.readAllBytes(target);
            if (bytes.length != expectedSizeBytes) {
                return new AudioVerificationResult(false, "", "MEDIA_SIZE_MISMATCH");
            }
            String actualSha = sha256Hex(bytes);
            if (!actualSha.equalsIgnoreCase(expectedSha256)) {
                return new AudioVerificationResult(false, "", "MEDIA_SHA256_MISMATCH");
            }
            return new AudioVerificationResult(
                    true, "sha256:" + actualSha + ":bytes=" + bytes.length, "");
        } catch (IOException ex) {
            return new AudioVerificationResult(false, "", "MEDIA_READ_ERROR");
        }
    }

    @Override
    public StrokeVerificationResult verifyStrokePayload(
            UUID assetId, String storageKey, String expectedSha256, long expectedSizeBytes) {
        if (storageRoot == null) {
            return new StrokeVerificationResult(
                    false, null, "", "STORAGE_ROOT_UNCONFIGURED_FAIL_CLOSED");
        }
        Path target = resolveSafe(storageKey);
        if (target == null || !Files.isRegularFile(target)) {
            return new StrokeVerificationResult(false, null, "", "STROKE_BYTES_MISSING");
        }
        try {
            byte[] bytes = Files.readAllBytes(target);
            if (bytes.length != expectedSizeBytes) {
                return new StrokeVerificationResult(false, null, "", "STROKE_SIZE_MISMATCH");
            }
            String actualSha = sha256Hex(bytes);
            if (!actualSha.equalsIgnoreCase(expectedSha256)) {
                return new StrokeVerificationResult(false, null, "", "STROKE_SHA256_MISMATCH");
            }
            JsonNode root = objectMapper.readTree(bytes);
            if (root == null || !root.isObject()) {
                return new StrokeVerificationResult(false, null, "", "STROKE_JSON_NOT_OBJECT");
            }
            JsonNode strokes = root.get("strokes");
            if (strokes == null || !strokes.isArray() || strokes.isEmpty()) {
                return new StrokeVerificationResult(false, null, "", "STROKE_ARRAY_MISSING");
            }
            for (JsonNode entry : strokes) {
                if (!entry.isTextual() || entry.asText().isBlank()) {
                    return new StrokeVerificationResult(
                            false, null, "", "STROKE_PATH_ENTRY_INVALID");
                }
            }
            int count = strokes.size();
            return new StrokeVerificationResult(
                    true,
                    count,
                    "sha256:" + actualSha + ":strokes=" + count,
                    "");
        } catch (IOException ex) {
            return new StrokeVerificationResult(false, null, "", "STROKE_JSON_CORRUPT");
        }
    }

    private Path resolveSafe(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.contains("..")) {
            return null;
        }
        Path resolved = storageRoot.resolve(storageKey).normalize();
        if (!resolved.startsWith(storageRoot)) {
            return null;
        }
        return resolved;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
