package com.laoban.learning.domain;

import static com.laoban.learning.domain.AuthoringDraft.require;

import java.util.Objects;
import java.util.UUID;

/** Experimental activation, never an entitlement or public release. */
public final class D1CandidatePublication {
    private D1CandidatePublication() {}

    public enum Action {
        PUBLISH,
        ROLLBACK
    }

    public record Command(
            UUID requestId,
            long version,
            UUID reportId,
            String reportDigest,
            UUID decisionId,
            String approvalDigest,
            UUID expectedActiveReleaseId,
            long expectedSequence,
            Action action) {
        public Command {
            require(
                    requestId != null
                            && version > 0
                            && version <= AuthoringDraft.MAX_VERSION
                            && reportId != null
                            && decisionId != null
                            && hash(reportDigest)
                            && hash(approvalDigest)
                            && expectedSequence >= 0
                            && expectedSequence < AuthoringDraft.MAX_VERSION
                            && ((expectedSequence == 0) == (expectedActiveReleaseId == null))
                            && action != null,
                    "INVALID_REQUEST",
                    "Exact candidate approval and activation CAS required");
        }

        public String pin(UUID draft) {
            return CandidateEvidence.digest(
                    "D1_CANDIDATE_ACTIVATION",
                    draft,
                    version,
                    reportId,
                    reportDigest,
                    decisionId,
                    approvalDigest,
                    expectedActiveReleaseId,
                    expectedSequence,
                    action);
        }
    }

    private static boolean hash(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    public record Active(UUID releaseId, long sequence) {}

    public record Release(
            UUID id, UUID draftId, UUID levelId, UUID reportId, UUID decisionId, UUID actorId) {}

    public record Event(
            UUID id,
            UUID levelId,
            UUID releaseId,
            UUID previousReleaseId,
            long sequence,
            Action action,
            UUID actorId) {
        public boolean distributionAuthorized() {
            return false;
        }
    }

    public static long next(Command command, Active active, UUID target, boolean sealed) {
        require(
                active.sequence() == command.expectedSequence()
                        && Objects.equals(active.releaseId(), command.expectedActiveReleaseId())
                        && !target.equals(active.releaseId()),
                "STALE_ACTIVE_POINTER",
                "Candidate active release changed");
        require(
                command.action() == Action.PUBLISH ? !sealed : sealed && active.sequence() > 0,
                "INVALID_ACTIVATION_STATE",
                "Publish requires new draft; rollback requires sealed history");
        return active.sequence() + 1;
    }
}
