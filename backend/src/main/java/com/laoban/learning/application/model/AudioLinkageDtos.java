package com.laoban.learning.application.model;

import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;

import java.time.Instant;
import java.util.UUID;

public final class AudioLinkageDtos {
    private AudioLinkageDtos() {}

    public record LinkTargetAudioCommand(
            UUID targetId,
            int targetRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            UUID audioAssetId,
            boolean bytesIntegrityVerified,
            UUID actorId) {}

    public record AudioAssetSnapshot(
            UUID assetId,
            String mediaType,
            String objectSha256,
            String status,
            String reviewStatus,
            String rightsStatus) {}

    public record AudioLinkView(
            UUID id,
            UUID targetId,
            int targetRevisionNo,
            ReadingRole readingRole,
            String readingDisplay,
            String canonicalReadingKey,
            UUID audioAssetId,
            String assetObjectSha256,
            AudioEligibilityStatus eligibilityStatus,
            String unavailableReason,
            UUID createdBy,
            Instant createdAt) {}
}
