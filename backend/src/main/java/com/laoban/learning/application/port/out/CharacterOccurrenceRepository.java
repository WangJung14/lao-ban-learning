package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.AssociatedStrokeAssetSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterRevisionSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.StoredOccurrenceRow;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.WordCharacterLinkSnapshot;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CharacterOccurrenceRepository {
    Optional<String> findWordRevisionHanzi(UUID wordId, int wordRevisionNo);

    List<WordCharacterLinkSnapshot> findWordCharacterLinks(UUID wordId, int wordRevisionNo);

    Optional<CharacterRevisionSnapshot> findCharacterRevision(UUID characterId, int revisionNo);

    Optional<AssociatedStrokeAssetSnapshot> findCharacterRevisionStrokeAsset(
            UUID characterId, int characterRevisionNo, UUID strokeAssetId);

    void insertOccurrence(
            UUID wordId,
            int wordRevisionNo,
            int codepointPosition,
            UUID characterId,
            int characterRevisionNo,
            UUID strokeAssetId,
            Integer declaredStrokeCount,
            StrokeEligibilityStatus snapshotStatus,
            String blockingReason,
            String snapshotAssetStatus,
            String snapshotReviewStatus,
            String snapshotRightsStatus,
            String verificationEvidenceRef,
            UUID actorId);

    List<StoredOccurrenceRow> findOccurrenceRows(UUID wordId, int wordRevisionNo);
}
