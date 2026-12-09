package com.laoban.learning.application.model;

import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CharacterOccurrenceDtos {
    private CharacterOccurrenceDtos() {}

    /**
     * Authoritative input: caller identifies character revision and optional strokeAssetId only.
     * Payload validity, stroke count, word_character_links association, and media rights are
     * verified authoritatively from DB + MediaContentVerifier (zero caller-supplied trust).
     */
    public record OccurrenceInput(
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId) {}

    public record RecordWordOccurrencesCommand(
            UUID wordId,
            int wordRevisionNo,
            List<OccurrenceInput> occurrences,
            UUID actorId) {}

    public record WordCharacterLinkSnapshot(
            int position,
            UUID characterId,
            int characterRevisionNo,
            String reading) {}

    public record CharacterRevisionSnapshot(
            UUID characterId, int revisionNo, String hanzi, Integer strokeCount) {}

    public record AssociatedStrokeAssetSnapshot(
            UUID assetId,
            String mediaType,
            String status,
            String reviewStatus,
            String rightsStatus,
            String objectSha256,
            long sizeBytes,
            String storageKey) {}

    public record StoredOccurrenceRow(
            UUID wordId,
            int wordRevisionNo,
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId,
            Integer declaredStrokeCount,
            StrokeEligibilityStatus snapshotEligibilityStatus,
            String blockingReason,
            String verificationEvidenceRef,
            String liveAssetStatus,
            String liveReviewStatus,
            String liveRightsStatus,
            String liveSha256,
            Long liveSizeBytes,
            String liveStorageKey,
            UUID createdBy,
            Instant createdAt) {}

    public record CharacterOccurrenceView(
            UUID wordId,
            int wordRevisionNo,
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId,
            Integer declaredStrokeCount,
            StrokeEligibilityStatus snapshotEligibilityStatus,
            StrokeEligibilityStatus liveEligibilityStatus,
            String blockingReason,
            String verificationEvidenceRef,
            UUID createdBy,
            Instant createdAt) {}
}
