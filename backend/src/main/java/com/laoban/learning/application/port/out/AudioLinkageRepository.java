package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.AudioLinkageDtos.AudioAssetSnapshot;
import com.laoban.learning.application.model.AudioLinkageDtos.AudioLinkView;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AudioLinkageRepository {
    boolean existsTargetRevision(UUID targetId, int targetRevisionNo);

    Optional<AudioAssetSnapshot> findAudioAssetById(UUID assetId);

    void insertAudioLink(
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
            UUID createdBy);

    Optional<AudioLinkView> findById(UUID id);

    List<AudioLinkView> findLinks(UUID targetId, int targetRevisionNo);
}
