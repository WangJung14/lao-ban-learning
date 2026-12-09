package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;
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
            UUID createdBy);

    Optional<ReviewPolicyView> findReviewPolicy(UUID policyId, int revisionNo);

    boolean existsCardForTargetAndDirection(UUID targetId, String directionCode);

    Optional<UUID> findCardTargetId(UUID cardId);

    boolean existsTargetRevision(UUID targetId, int targetRevisionNo);

    boolean existsRubricRevisionForTarget(UUID rubricId, int rubricRevisionNo, UUID targetId);

    int latestCardSemanticVersion(UUID cardId);

    void insertCardDefinition(UUID cardId, UUID targetId, String directionCode, UUID createdBy);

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
            UUID createdBy);

    Optional<CardVersionView> findCardVersion(UUID cardId, int semanticVersion);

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
