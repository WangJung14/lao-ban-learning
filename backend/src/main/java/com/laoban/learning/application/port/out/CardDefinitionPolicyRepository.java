package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;
import com.laoban.learning.application.model.CardPolicyDtos.TargetRevisionSemantics;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface CardDefinitionPolicyRepository {
    int nextPolicyRevisionNo(UUID policyId);

    void insertReviewPolicy(
            UUID policyId,
            int revisionNo,
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            String policyDocumentJson,
            String semanticDigest,
            UUID actorId);

    Optional<ReviewPolicyView> findReviewPolicy(UUID policyId, int revisionNo);

    boolean existsCardForTargetAndDirection(UUID targetId, String directionCode);

    Optional<TargetRevisionSemantics> findTargetRevisionSemantics(UUID targetId, int revisionNo);

    /**
     * S1-TL-02: Verifies rubric revision matches EXACT (targetId, targetRevisionNo) AND
     * recognition question kind ('HANZI_TO_MEANING').
     */
    boolean existsRecognitionRubricRevisionForTargetRevision(
            UUID rubricId, int rubricRevisionNo, UUID targetId, int targetRevisionNo);

    boolean existsReviewPolicy(UUID policyId, int revisionNo);

    void insertCardDefinition(UUID cardId, UUID targetId, String directionCode, UUID actorId);

    void insertCardVersion(
            UUID cardId,
            int semanticVersion,
            UUID targetId,
            int targetRevisionNo,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo,
            String semanticDigest,
            UUID actorId);

    Optional<CardVersionView> findCardVersion(UUID cardId, int semanticVersion);

    Optional<UUID> findCardTargetId(UUID cardId);

    int latestCardSemanticVersion(UUID cardId);

    /**
     * Returns the current effective target revision of (cardId, semanticVersion):
     * GREATEST(pinned target_revision_no, MAX(COMPATIBLE_EDITORIAL_REUSE new_target_revision_no)).
     */
    Optional<Integer> findEffectiveCardTargetRevision(UUID cardId, int semanticVersion);

    void insertCompatibilityDecision(
            UUID decisionId,
            UUID oldCardId,
            int oldSemanticVersion,
            UUID newCardId,
            int newSemanticVersion,
            UUID targetId,
            int oldTargetRevisionNo,
            int newTargetRevisionNo,
            CompatibilityOutcome outcome,
            String evidenceRef,
            UUID actorId);

    Optional<CompatibilityDecisionView> findCompatibilityDecision(UUID decisionId);
}
