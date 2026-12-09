package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.AudioLinkageDtos.AssociatedAudioAssetSnapshot;
import com.laoban.learning.application.model.AudioLinkageDtos.StoredAudioLinkRow;
import com.laoban.learning.application.model.AudioLinkageDtos.TargetWordBinding;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AudioLinkageRepository {
    Optional<TargetWordBinding> findTargetWordBinding(UUID targetId, int targetRevisionNo);

    boolean existsWordCharacterLink(
            UUID wordId, int wordRevisionNo, UUID characterId, int characterRevisionNo);

    Optional<AssociatedAudioAssetSnapshot> findWordRevisionAudioAsset(
            UUID wordId, int wordRevisionNo, UUID audioAssetId);

    Optional<AssociatedAudioAssetSnapshot> findCharacterRevisionAudioAsset(
            UUID characterId, int characterRevisionNo, UUID audioAssetId);

    void insertAudioLink(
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
            AudioEligibilityStatus snapshotStatus,
            String unavailableReason,
            String snapshotAssetStatus,
            String snapshotReviewStatus,
            String snapshotRightsStatus,
            String verificationEvidenceRef,
            UUID actorId);

    Optional<StoredAudioLinkRow> findRowById(UUID id);

    List<StoredAudioLinkRow> findRows(UUID targetId, int targetRevisionNo);
}
