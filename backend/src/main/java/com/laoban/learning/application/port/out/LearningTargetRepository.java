package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.LearningTargetDtos.CatalogWordRevisionSnapshot;
import com.laoban.learning.application.model.LearningTargetDtos.TargetRevisionView;

import java.util.Optional;
import java.util.UUID;

public interface LearningTargetRepository {
    Optional<CatalogWordRevisionSnapshot> findCatalogWordRevision(UUID wordId, int wordRevisionNo);

    boolean existsPrimaryTargetForWord(UUID wordId);

    boolean existsTargetCodeForWord(UUID wordId, String targetCode);

    Optional<UUID> findTargetWordId(UUID targetId);

    int nextTargetRevisionNo(UUID targetId);

    void insertTarget(
            UUID targetId, UUID wordId, String targetCode, boolean primary, UUID createdBy);

    void insertTargetRevision(
            UUID targetId,
            int revisionNo,
            UUID wordId,
            int wordRevisionNo,
            String senseGlossVi,
            String canonicalReading,
            String contextNote,
            String provenanceRef,
            String semanticDigest,
            UUID createdBy);

    Optional<TargetRevisionView> findRevision(UUID targetId, int revisionNo);
}
