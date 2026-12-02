package com.laoban.media.domain;

import java.util.Objects;

/** Source metadata is independent of the stored bytes. JSON is verified at the persistence boundary. */
public record MediaDeclaration(
        StoredObject object,
        SourceType sourceType,
        String provider,
        String sourceReference,
        String licenseReference,
        String provenanceJson
) {
    public enum SourceType { NATIVE, TTS, EXTERNAL, MANUAL }

    public MediaDeclaration {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(sourceType, "sourceType");
        if (MediaType.of(object.key().format()) != MediaType.AUDIO
                && (sourceType == SourceType.NATIVE || sourceType == SourceType.TTS)) {
            throw new IllegalArgumentException("Audio source type requires audio");
        }
        requireText(provider, 100);
        requireText(sourceReference, 2000);
        requireText(licenseReference, 2000);
        if (provenanceJson == null) {
            provenanceJson = "{}";
        }
    }

    private static void requireText(String value, int max) {
        if (value == null || value.isBlank() || !value.equals(value.strip())
                || value.length() > max || value.codePoints().anyMatch(
                    cp -> Character.isISOControl(cp) || (cp >= 0xD800 && cp <= 0xDFFF))) {
            throw new IllegalArgumentException("Invalid source metadata");
        }
    }
}
