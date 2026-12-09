package com.laoban.release.domain;

import com.laoban.release.domain.ReleaseValidation.Counts;

import java.time.Instant;
import java.util.UUID;

public final class ReleaseCommands {
    private ReleaseCommands() {}

    public record VersionLabel(long expectedDraftVersion, String version, String reason) {}

    public record Publish(
            UUID draftId,
            long expectedDraftVersion,
            UUID expectedActiveReleaseId,
            String validationDigest,
            String reason) {}

    public record Rollback(UUID targetReleaseId, UUID expectedActiveReleaseId, String reason) {}

    public record TextRights(
            String contentDigest,
            Long expectedDraftVersion,
            UUID expectedDecisionId,
            String status,
            boolean offlineAllowed,
            String evidenceReference,
            String reason) {}

    public record Decision(
            UUID id,
            UUID releaseId,
            String contentDigest,
            String status,
            boolean offlineAllowed,
            Instant decidedAt) {}

    public record AdminRelease(
            UUID id,
            UUID levelId,
            String version,
            String status,
            String kind,
            String contentDigest,
            Long draftVersion,
            Instant sealedAt,
            Counts counts,
            String textRightsStatus,
            UUID textRightsDecisionId,
            boolean offlineAllowed) {}

    public record PublicRelease(
            UUID id,
            UUID levelId,
            String version,
            String contentDigest,
            int schemaVersion,
            Counts counts) {}

    public record Result(PublicRelease release, UUID previousReleaseId) {}

    public record Page(
            java.util.List<AdminRelease> items,
            int page,
            int size,
            long totalElements,
            long totalPages) {}
}
