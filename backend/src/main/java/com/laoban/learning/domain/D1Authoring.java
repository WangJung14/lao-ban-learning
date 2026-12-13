package com.laoban.learning.domain;

import java.util.List;
import java.util.UUID;

public final class D1Authoring {
    private D1Authoring() {}

    public static final long MAX_REVISION = 9_007_199_254_740_991L;
    public static final int MAX_REQUEST_BYTES = 262_144;

    public enum Collection {
        targets,
        readings,
        rubrics,
        templates,
        cards,
        policies,
        compatibility
    }

    public enum Operation {
        APPEND,
        UPDATE,
        REMOVE
    }

    public record Ref(UUID id, long revision) {}

    public record Item(Collection collection, Ref ref, String canonicalBody, String bodyDigest) {}

    public record Command(Collection collection, Operation operation, Ref expected, Item value) {
        public UUID itemId() {
            return operation == Operation.APPEND ? value.ref().id() : expected.id();
        }
    }

    public record Create(
            AuthoringDraft.Create root,
            UUID expectedActive,
            UUID baseRelease,
            String payloadDigest) {}

    public record Apply(
            UUID requestId, long version, List<Command> commands, String payloadDigest) {}

    public record Page(long version, List<Item> items, String nextCursor) {}

    public record Summary(
            UUID draftId,
            UUID learningReleaseId,
            UUID levelId,
            AuthoringDraft.CatalogPin dependency,
            long rowVersion,
            String state,
            UUID expectedActiveReleaseId) {
        public static Summary from(AuthoringDraft.Snapshot draft, long version) {
            return new Summary(
                    draft.id(),
                    draft.reservedReleaseId(),
                    draft.dependency().levelId(),
                    draft.dependency(),
                    version,
                    draft.closed() ? "CLOSED" : "OPEN",
                    null);
        }
    }
}
