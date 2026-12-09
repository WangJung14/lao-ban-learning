package com.laoban.learning.application.model;

import java.time.Instant;
import java.util.UUID;

public final class LearningTargetDtos {
    private LearningTargetDtos() {}

    public record CreateTargetCommand(
            UUID wordId,
            int wordRevisionNo,
            String targetCode,
            boolean primary,
            String senseGlossVi,
            String reading,
            String contextNote,
            String provenanceRef,
            UUID actorId) {}

    public record AddTargetRevisionCommand(
            UUID targetId,
            UUID wordId,
            int wordRevisionNo,
            String senseGlossVi,
            String reading,
            String contextNote,
            String provenanceRef,
            UUID actorId) {}

    public record CatalogWordRevisionSnapshot(
            UUID wordId, int revisionNo, String hanzi, String pinyin, String meaningVi) {}

    public record TargetRevisionView(
            UUID targetId,
            int revisionNo,
            UUID wordId,
            int wordRevisionNo,
            String targetCode,
            boolean primary,
            String senseGlossVi,
            String canonicalReading,
            String contextNote,
            String provenanceRef,
            String semanticDigest,
            String catalogHanzi,
            String catalogPinyin,
            String catalogMeaningVi,
            UUID createdBy,
            Instant createdAt) {}
}
