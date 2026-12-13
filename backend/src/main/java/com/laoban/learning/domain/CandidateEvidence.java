package com.laoban.learning.domain;

import static com.laoban.learning.domain.AuthoringDraft.require;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Internal evidence pins. Not the approved D1 wire canonicalization or authorization. */
public final class CandidateEvidence {
    private CandidateEvidence() {}

    public enum Duty {
        EDITORIAL,
        RIGHTS,
        REHEARSAL
    }

    public enum Action {
        PUBLISH_CHECK,
        ROLLBACK_CHECK
    }

    public record Pin(String kind, String key, String value) {
        public Pin {
            require(
                    kind != null && key != null && value != null,
                    "INVALID_PIN",
                    "Evidence pin cannot contain null");
        }
    }

    public record Counts(
            long catalogWords,
            long boundWords,
            long completeQuizzes,
            long missingAudio,
            long missingStroke,
            long ineligibleAssets,
            boolean catalogRightsCurrent) {
        public boolean databaseChecksPass() {
            return catalogWords > 0
                    && catalogWords == boundWords
                    && boundWords == completeQuizzes
                    && missingAudio == 0
                    && missingStroke == 0
                    && ineligibleAssets == 0
                    && catalogRightsCurrent;
        }
    }

    public record Snapshot(
            UUID draftId, long version, String contentPin, String rightsPin, Counts counts) {
        public boolean databaseChecksPass() {
            return counts.databaseChecksPass();
        }
    }

    public record Report(UUID id, Snapshot snapshot, UUID actorId) {}

    public record Decision(
            UUID id, UUID reportId, Duty duty, UUID actorId, boolean approved, UUID previousId) {}

    public record Receipt(String operation, String payloadPin, UUID resultId) {}

    public record Result(UUID id, boolean replayed) {
        /** Even successful rehearsal is never a distribution grant. */
        public boolean distributionAuthorized() {
            return false;
        }
    }

    public record Validate(UUID draftId, UUID requestId, long version) {
        public Validate {
            checkCommand(draftId, requestId, version);
        }

        public String payloadPin() {
            return digest("VALIDATE", draftId, version);
        }
    }

    public record Review(
            UUID draftId,
            UUID requestId,
            long version,
            UUID reportId,
            Duty duty,
            UUID expectedPreviousId,
            boolean approved,
            String evidenceRef) {
        public Review {
            checkCommand(draftId, requestId, version);
            require(
                    reportId != null && (duty == Duty.EDITORIAL || duty == Duty.RIGHTS),
                    "INVALID_REVIEW",
                    "An exact report and review duty are required");
            require(
                    evidenceRef != null
                            && !evidenceRef.isBlank()
                            && evidenceRef.length() <= 500
                            && Normalizer.isNormalized(evidenceRef, Normalizer.Form.NFC)
                            && evidenceRef.codePoints().noneMatch(Character::isISOControl),
                    "INVALID_EVIDENCE",
                    "Bounded NFC evidence reference required");
        }

        public String payloadPin() {
            return digest(
                    duty, draftId, version, reportId, expectedPreviousId, approved, evidenceRef);
        }
    }

    public record Rehearse(
            UUID draftId,
            UUID requestId,
            long version,
            UUID reportId,
            UUID editorialId,
            UUID rightsId,
            Action action) {
        public Rehearse {
            checkCommand(draftId, requestId, version);
            require(
                    reportId != null && editorialId != null && rightsId != null && action != null,
                    "INVALID_REHEARSAL",
                    "Exact report, decisions and rehearsal action required");
        }

        public String payloadPin() {
            return digest(action, draftId, version, reportId, editorialId, rightsId);
        }
    }

    public enum ActivationAction {
        SIMULATE_PUBLISH,
        SIMULATE_ROLLBACK
    }

    public record Activation(
            UUID draftId,
            UUID requestId,
            long version,
            UUID reportId,
            UUID editorialId,
            UUID rightsId,
            ActivationAction action,
            UUID expectedActiveDraftId,
            long expectedSequence) {
        public Activation {
            checkCommand(draftId, requestId, version);
            require(
                    reportId != null
                            && editorialId != null
                            && rightsId != null
                            && action != null
                            && expectedSequence >= 0
                            && expectedSequence < AuthoringDraft.MAX_VERSION
                            && ((expectedSequence == 0) == (expectedActiveDraftId == null)),
                    "INVALID_ACTIVATION",
                    "Exact evidence and active pointer CAS required");
        }

        public String payloadPin() {
            return digest(
                    action,
                    draftId,
                    version,
                    reportId,
                    editorialId,
                    rightsId,
                    expectedActiveDraftId,
                    expectedSequence);
        }
    }

    public record Active(UUID draftId, long sequence) {
        public static Active empty() {
            return new Active(null, 0);
        }
    }

    public record Seal(UUID draftId, UUID reportId, UUID editorialId, UUID rightsId) {}

    public static long nextActivation(Activation command, Active active, boolean sealed) {
        require(
                java.util.Objects.equals(command.expectedActiveDraftId(), active.draftId())
                        && command.expectedSequence() == active.sequence(),
                "STALE_ACTIVE_POINTER",
                "Candidate activation pointer changed");
        require(
                !command.draftId().equals(active.draftId()),
                "ALREADY_ACTIVE",
                "Candidate already active");
        require(
                command.action() == ActivationAction.SIMULATE_PUBLISH
                        ? !sealed
                        : sealed && active.sequence() > 0,
                "INVALID_ACTIVATION_STATE",
                "Publish requires an open draft; rollback requires sealed history");
        return active.sequence() + 1;
    }

    private static void checkCommand(UUID draftId, UUID requestId, long version) {
        require(
                draftId != null
                        && requestId != null
                        && version > 0
                        && version <= AuthoringDraft.MAX_VERSION,
                "INVALID_COMMAND",
                "Exact draft version and request ID required");
    }

    public static String digest(Object... values) {
        var parts = new ArrayList<String>();
        parts.add("learning-candidate-command-v1");
        for (Object value : values) {
            parts.add(value == null ? "ABSENT" : "VALUE");
            if (value != null) parts.add(value.toString());
        }
        return CanonicalDigest.sha256Hex(parts);
    }

    public static String pins(String scope, AuthoringDraft.Snapshot draft, List<Pin> rows) {
        var sorted =
                rows.stream()
                        .sorted(Comparator.comparing(Pin::kind).thenComparing(Pin::key))
                        .toList();
        var parts = new ArrayList<String>();
        parts.add("learning-candidate-pins-v1");
        parts.add(scope);
        parts.add(draft.id().toString());
        parts.add(Long.toString(draft.version()));
        parts.add(draft.dependency().releaseId().toString());
        parts.add(draft.dependency().contentDigest());
        parts.add(Integer.toString(sorted.size()));
        Pin previous = null;
        for (Pin pin : sorted) {
            require(
                    previous == null
                            || !previous.kind().equals(pin.kind())
                            || !previous.key().equals(pin.key()),
                    "DUPLICATE_EVIDENCE_PIN",
                    "Duplicate evidence pin key");
            parts.add(pin.kind());
            parts.add(pin.key());
            parts.add(pin.value());
            previous = pin;
        }
        return CanonicalDigest.sha256Hex(parts);
    }

    public static void requireCurrent(Report report, Snapshot current) {
        require(
                report.snapshot().equals(current),
                "STALE_EVIDENCE",
                "Draft content, version or current rights changed");
    }

    public static void requireApprovals(Report report, Decision editorial, Decision rights) {
        require(
                report.snapshot().databaseChecksPass(),
                "VALIDATION_INCOMPLETE",
                "Database closure or rights check failed");
        require(
                editorial != null
                        && rights != null
                        && editorial.reportId().equals(report.id())
                        && rights.reportId().equals(report.id())
                        && editorial.duty() == Duty.EDITORIAL
                        && rights.duty() == Duty.RIGHTS
                        && editorial.approved()
                        && rights.approved()
                        && !editorial.actorId().equals(rights.actorId()),
                "APPROVALS_REQUIRED",
                "Distinct editorial and rights approvals for exact report required");
    }
}
