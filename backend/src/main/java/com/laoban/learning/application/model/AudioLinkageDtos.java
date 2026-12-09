package com.laoban.learning.application.model;

import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.PinyinNormalizer.NotationMode;

import java.time.Instant;
import java.util.UUID;

public final class AudioLinkageDtos {
    private AudioLinkageDtos() {}

    public record LinkTargetAudioCommand(
            UUID targetId,
            int targetRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            NotationMode notationMode,
            UUID characterId,
            Integer characterRevisionNo,
            UUID audioAssetId,
            UUID actorId) {}

    public record TargetWordBinding(
            UUID targetId,
            int targetRevisionNo,
            UUID wordId,
            int wordRevisionNo,
            String canonicalReading) {}

    public record AssociatedAudioAssetSnapshot(
            UUID assetId,
            String mediaType,
            String linkedReading,
            String status,
            String reviewStatus,
            String rightsStatus,
            String objectSha256,
            long sizeBytes,
            String storageKey) {}

    public record StoredAudioLinkRow(
            UUID id,
            UUID targetId,
            int targetRevisionNo,
            UUID wordId,
            Integer wordRevisionNo,
            UUID characterId,
            Integer characterRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            String canonicalReadingKey,
            UUID audioAssetId,
            String assetObjectSha256,
            AudioEligibilityStatus snapshotEligibilityStatus,
            String unavailableReason,
            String verificationEvidenceRef,
            String liveAssetStatus,
            String liveReviewStatus,
            String liveRightsStatus,
            Long liveSizeBytes,
            String liveStorageKey,
            UUID createdBy,
            Instant createdAt) {}

    public record AudioLinkView(
            UUID id,
            UUID targetId,
            int targetRevisionNo,
            UUID wordId,
            Integer wordRevisionNo,
            UUID characterId,
            Integer characterRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            String canonicalReadingKey,
            UUID audioAssetId,
            String assetObjectSha256,
            AudioEligibilityStatus snapshotEligibilityStatus,
            AudioEligibilityStatus liveEligibilityStatus,
            String unavailableReason,
            String verificationEvidenceRef,
            UUID createdBy,
            Instant createdAt) {}
}
