package com.laoban.learning.application.model;

import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CharacterOccurrenceDtos {
    private CharacterOccurrenceDtos() {}

    public record OccurrenceInput(
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId,
            boolean strokePayloadValid,
            Integer payloadStrokeCount) {}

    public record RecordWordOccurrencesCommand(
            UUID wordId, int wordRevisionNo, List<OccurrenceInput> occurrences, UUID actorId) {}

    public record CharacterRevisionSnapshot(
            UUID characterId, int revisionNo, String hanzi, Integer strokeCount) {}

    public record StrokeAssetSnapshot(
            UUID assetId,
            String mediaType,
            String status,
            String reviewStatus,
            String rightsStatus) {}

    public record CharacterOccurrenceView(
            UUID wordId,
            int wordRevisionNo,
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            String characterHanzi,
            UUID strokeAssetId,
            Integer declaredStrokeCount,
            StrokeEligibilityStatus eligibilityStatus,
            String blockingReason,
            UUID createdBy,
            Instant createdAt) {}
}
