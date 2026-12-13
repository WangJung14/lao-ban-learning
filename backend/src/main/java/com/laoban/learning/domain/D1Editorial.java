package com.laoban.learning.domain;

import java.util.UUID;

public final class D1Editorial {
    private D1Editorial() {}

    public record Subject(
            String kind,
            String canonicalSubject,
            String key,
            String bodyDigest,
            UUID parentId,
            long parentRevision,
            boolean approvalAllowed) {}

    public record ReviewCommand(
            UUID requestId,
            long version,
            AuthoringDraft.CatalogPin dependency,
            String contextDigest,
            String kind,
            String canonicalSubject,
            String subjectKey,
            UUID parentId,
            long parentRevision,
            String bodyDigest,
            String decision,
            String evidenceRef,
            String requestDigest) {}

    public record DraftPins(String contentDigest, String contextDigest, String reviewSetDigest) {
        public boolean fullyReviewed() {
            return reviewSetDigest != null;
        }
    }

    public record RightsCommand(
            UUID requestId,
            long version,
            String contentDigest,
            UUID expectedDecisionId,
            String status,
            boolean offlineAllowed,
            String evidenceRef,
            String requestDigest) {}

    public record RightsDecision(
            UUID id,
            UUID draftId,
            long version,
            UUID learningReleaseId,
            DraftPins pins,
            String status,
            boolean offlineAllowed,
            UUID actorId,
            UUID previousId,
            boolean actorCurrent) {}

    public record RightsReceipt(
            UUID decisionId, String contentDigest, String status, boolean offlineAllowed) {
        public static RightsReceipt from(RightsDecision decision) {
            return new RightsReceipt(
                    decision.id(),
                    decision.pins().contentDigest(),
                    decision.status(),
                    decision.offlineAllowed());
        }
    }

    public record ValidateCommand(
            UUID requestId, long version, UUID expectedActive, String requestDigest) {}

    public record Review(
            UUID id,
            UUID draftId,
            long version,
            String subjectKey,
            String subjectJson,
            String bodyDigest,
            String contextDigest,
            UUID reviewerId,
            String decision,
            String reviewDigest,
            boolean reviewerCurrent) {
        public boolean current(Subject subject, long draftVersion, String context) {
            return reviewerCurrent
                    && version == draftVersion
                    && contextDigest.equals(context)
                    && bodyDigest.equals(subject.bodyDigest())
                    && subjectKey.equals(subject.key());
        }
    }

    public record ItemReviews(D1Authoring.Item item, java.util.List<View> views) {
        public ItemReviews {
            views = java.util.List.copyOf(views);
        }
    }

    public record View(Subject subject, String state, UUID reviewId, String reviewDigest) {}

    public record Receipt(UUID reviewId, String reviewDigest, long draftVersion, String result) {
        public static Receipt from(Review review) {
            return new Receipt(
                    review.id(), review.reviewDigest(), review.version(), review.decision());
        }
    }
}
