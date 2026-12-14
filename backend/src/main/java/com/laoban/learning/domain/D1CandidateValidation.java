package com.laoban.learning.domain;

import static com.laoban.learning.domain.AuthoringDraft.require;

import java.util.UUID;

public final class D1CandidateValidation {
    private D1CandidateValidation() {}

    public record Payload(String canonicalJson, String digest) {}

    public record Report(
            UUID id,
            UUID draftId,
            long version,
            UUID materializationId,
            UUID rightsId,
            UUID actorId,
            Payload payload) {}

    public enum Result {
        APPROVED,
        REJECTED
    }

    public record Review(
            UUID requestId,
            long version,
            UUID reportId,
            String reportDigest,
            UUID expectedPreviousId,
            Result result,
            String evidenceRef) {
        public Review {
            require(
                    requestId != null
                            && version > 0
                            && version <= AuthoringDraft.MAX_VERSION
                            && reportId != null
                            && reportDigest != null
                            && reportDigest.matches("[0-9a-f]{64}")
                            && result != null
                            && evidenceRef != null
                            && !evidenceRef.isBlank()
                            && evidenceRef.length() <= 2000
                            && java.text.Normalizer.isNormalized(
                                    evidenceRef, java.text.Normalizer.Form.NFC)
                            && evidenceRef.codePoints().noneMatch(Character::isISOControl),
                    "INVALID_REQUEST",
                    "Exact candidate report and bounded evidence required");
        }
    }

    public record Decision(
            UUID id,
            UUID draftId,
            UUID reportId,
            UUID reviewerId,
            Result result,
            String approvalDigest,
            UUID previousId) {}
}
