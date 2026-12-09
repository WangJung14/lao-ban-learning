package com.laoban.learning.application.port.out;

import java.util.UUID;

/**
 * Authoritative media bytes and stroke-payload verification port (S1-TL-01). Services never trust
 * caller-supplied integrity booleans or stroke counts; implementations must verify actual stored
 * bytes against media_objects metadata and fail closed when storage or verification is unavailable.
 */
public interface MediaContentVerifier {
    record AudioVerificationResult(boolean verified, String evidenceRef, String failureCode) {}

    record StrokeVerificationResult(
            boolean verified,
            Integer parsedStrokeCount,
            String evidenceRef,
            String failureCode) {}

    AudioVerificationResult verifyAudioBytes(
            UUID assetId, String storageKey, String expectedSha256, long expectedSizeBytes);

    StrokeVerificationResult verifyStrokePayload(
            UUID assetId, String storageKey, String expectedSha256, long expectedSizeBytes);
}
