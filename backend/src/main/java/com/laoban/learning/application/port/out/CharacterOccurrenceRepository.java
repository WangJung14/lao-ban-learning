package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterOccurrenceView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterRevisionSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.StrokeAssetSnapshot;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CharacterOccurrenceRepository {
    Optional<String> findWordRevisionHanzi(UUID wordId, int wordRevisionNo);

    Optional<CharacterRevisionSnapshot> findCharacterRevision(
            UUID characterId, int characterRevisionNo);

    Optional<StrokeAssetSnapshot> findStrokeAsset(UUID assetId);

    void insertOccurrence(
            UUID wordId,
            int wordRevisionNo,
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId,
            Integer declaredStrokeCount,
            StrokeEligibilityStatus eligibilityStatus,
            String blockingReason,
            UUID createdBy);

    List<CharacterOccurrenceView> findOccurrences(UUID wordId, int wordRevisionNo);
}
