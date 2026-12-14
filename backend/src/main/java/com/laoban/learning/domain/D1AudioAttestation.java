package com.laoban.learning.domain;

import java.util.List;
import java.util.UUID;

public final class D1AudioAttestation {
    private D1AudioAttestation() {}

    public enum Decision {
        APPROVED,
        REJECTED
    }

    public record Command(
            UUID requestId,
            long draftVersion,
            D1Authoring.Ref reading,
            String readingDigest,
            UUID associationId,
            long assetRowVersion,
            String sha256,
            UUID expectedPrevious,
            Decision decision,
            String evidenceRef) {
        public Command {
            AuthoringDraft.require(
                    requestId != null
                            && draftVersion > 0
                            && reading != null
                            && reading.id() != null
                            && reading.revision() > 0
                            && hash(readingDigest)
                            && associationId != null
                            && assetRowVersion > 0
                            && hash(sha256)
                            && decision != null
                            && evidenceRef != null
                            && !evidenceRef.isBlank()
                            && evidenceRef.length() <= 500
                            && evidenceRef.codePoints().noneMatch(Character::isISOControl)
                            && java.text.Normalizer.isNormalized(
                                    evidenceRef, java.text.Normalizer.Form.NFC),
                    "INVALID_REQUEST",
                    "Exact audio review pins and independent evidence required");
        }

        public String requestPin() {
            return CanonicalDigest.sha256Hex(
                    List.of(
                            "D1_AUDIO_ATTESTATION_REQUEST_V1",
                            Long.toString(draftVersion),
                            reading.id().toString(),
                            Long.toString(reading.revision()),
                            readingDigest,
                            associationId.toString(),
                            Long.toString(assetRowVersion),
                            sha256,
                            expectedPrevious == null ? "ABSENT" : expectedPrevious.toString(),
                            decision.name(),
                            evidenceRef));
        }
    }

    public record Candidate(
            UUID draftId,
            long draftVersion,
            D1Authoring.Ref reading,
            String readingDigest,
            String readingBody,
            UUID associationId,
            UUID assetId,
            long assetRowVersion,
            String hanzi,
            String format,
            String sha256,
            long sizeBytes,
            String catalogJson) {
        public boolean matches(Command command) {
            return draftVersion == command.draftVersion()
                    && reading.equals(command.reading())
                    && readingDigest.equals(command.readingDigest())
                    && associationId.equals(command.associationId())
                    && assetRowVersion == command.assetRowVersion()
                    && sha256.equals(command.sha256());
        }
    }

    public record Receipt(UUID id, Decision decision, String requestPin, String assetRef) {}

    private static boolean hash(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }
}
