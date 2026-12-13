package com.laoban.learning.domain;

import java.util.List;
import java.util.UUID;

public final class D1MediaEvidence {
    private D1MediaEvidence() {}

    public record Asset(
            UUID id,
            long rowVersion,
            String format,
            String sha256,
            long sizeBytes,
            UUID offlineDecisionId,
            boolean allowed) {}

    public record Snapshot(
            UUID draftId,
            long draftVersion,
            AuthoringDraft.CatalogPin dependency,
            UUID textDecisionId,
            String catalogRightsDigest,
            long missingWordAudio,
            long missingCharacterStroke,
            List<Asset> assets) {
        public Snapshot {
            assets = List.copyOf(assets);
        }
    }

    public record Issue(String code, UUID assetId) {}

    public record Result(
            UUID draftId,
            long version,
            long checkedAssets,
            long checkedBytes,
            long totalIssues,
            List<Issue> issues,
            boolean truncated,
            Snapshot snapshot) {
        public Result {
            issues = List.copyOf(issues);
            if (snapshot == null
                    || !snapshot.draftId().equals(draftId)
                    || snapshot.draftVersion() != version)
                throw new IllegalArgumentException("Media result must bind its captured snapshot");
        }

        public boolean mediaChecksPass() {
            return totalIssues == 0;
        }

        /** Point-in-time byte evidence never confers publication rights. */
        public boolean distributionAuthorized() {
            return false;
        }
    }
}
