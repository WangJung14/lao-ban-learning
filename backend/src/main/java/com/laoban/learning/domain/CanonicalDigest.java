package com.laoban.learning.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** Deterministic SHA-256 canonical digest helper for learning definitions. */
public final class CanonicalDigest {
    private CanonicalDigest() {}

    public static String sha256Hex(List<String> canonicalParts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : canonicalParts) {
                byte[] bytes = (part == null ? "" : part).getBytes(StandardCharsets.UTF_8);
                digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) ':');
                digest.update(bytes);
                digest.update((byte) '\n');
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
