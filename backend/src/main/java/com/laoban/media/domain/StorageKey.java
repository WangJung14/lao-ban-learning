package com.laoban.media.domain;

import java.util.Objects;
import java.util.regex.Pattern;

public record StorageKey(MediaFormat format, String sha256) {

    private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");

    public StorageKey {
        Objects.requireNonNull(format, "Media format is required");
        if (sha256 == null || !SHA256.matcher(sha256).matches()) {
            throw new IllegalArgumentException("Invalid SHA-256 storage key");
        }
    }

    public String relativePath() {
        return format.directory()
                + "/"
                + sha256.substring(0, 2)
                + "/"
                + sha256
                + "."
                + format.extension();
    }
}
