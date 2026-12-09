package com.laoban.learning.application.model;

import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;
import com.laoban.learning.domain.CardPolicyDomainRules.Fsrs6PolicyDocument;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class CardPolicyDtos {
    private CardPolicyDtos() {}

    public record CreateReviewPolicyCommand(
            UUID policyId,
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            Fsrs6PolicyDocument policyDocument,
            UUID actorId) {}

    public record CreateCardDefinitionCommand(
            UUID targetId,
            int targetRevisionNo,
            String directionCode,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo,
            UUID actorId) {}

    public record RecordEditorialCompatibilityCommand(
            UUID cardId,
            int semanticVersion,
            UUID targetId,
            int oldTargetRevisionNo,
            int newTargetRevisionNo,
            String evidenceRef,
            UUID actorId) {}

    public record CreateCardSemanticVersionCommand(
            UUID cardId,
            UUID targetId,
            int priorTargetRevisionNo,
            int targetRevisionNo,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo,
            String compatibilityEvidenceRef,
            UUID actorId) {}

    public record TargetRevisionSemantics(
            UUID targetId,
            int revisionNo,
            UUID wordId,
            int wordRevisionNo,
            boolean primary,
            String senseGlossVi,
            String canonicalReading) {}

    public record ReviewPolicyView(
            UUID policyId,
            int revisionNo,
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            String policyDocumentJson,
            String semanticDigest,
            UUID createdBy,
            Instant createdAt) {}

    public record CardVersionView(
            UUID cardId,
            int semanticVersion,
            UUID targetId,
            int targetRevisionNo,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo,
            String semanticDigest,
            UUID createdBy,
            Instant createdAt) {}

    public record CompatibilityDecisionView(
            UUID id,
            UUID oldCardId,
            int oldSemanticVersion,
            UUID newCardId,
            int newSemanticVersion,
            UUID targetId,
            int oldTargetRevisionNo,
            int newTargetRevisionNo,
            CompatibilityOutcome outcome,
            String evidenceRef,
            UUID actorId,
            Instant decidedAt) {}
}
