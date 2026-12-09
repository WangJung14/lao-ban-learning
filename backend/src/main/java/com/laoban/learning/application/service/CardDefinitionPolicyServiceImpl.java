package com.laoban.learning.application.service;

import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardDefinitionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateCardSemanticVersionCommand;
import com.laoban.learning.application.model.CardPolicyDtos.CreateReviewPolicyCommand;
import com.laoban.learning.application.model.CardPolicyDtos.RecordEditorialCompatibilityCommand;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;
import com.laoban.learning.application.model.CardPolicyDtos.TargetRevisionSemantics;
import com.laoban.learning.application.port.in.CardDefinitionPolicyService;
import com.laoban.learning.application.port.out.CardDefinitionPolicyRepository;
import com.laoban.learning.domain.CardPolicyDomainRules;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class CardDefinitionPolicyServiceImpl implements CardDefinitionPolicyService {
    private final CardDefinitionPolicyRepository repository;

    public CardDefinitionPolicyServiceImpl(CardDefinitionPolicyRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public ReviewPolicyView createReviewPolicy(CreateReviewPolicyCommand command) {
        if (command == null || command.actorId() == null) {
            throw new LearningValidationException(
                    "POLICY_COMMAND_INVALID", "actorId is required");
        }
        CardPolicyDomainRules.validateReviewPolicy(
                command.algorithmName(),
                command.libraryPin(),
                command.targetRetention(),
                command.policySchemaVersion(),
                command.policyDocument());

        String canonicalJson = CardPolicyDomainRules.toCanonicalPolicyJson(command.policyDocument());
        UUID policyId = command.policyId() == null ? UUID.randomUUID() : command.policyId();
        int nextRev = repository.nextPolicyRevisionNo(policyId);
        String digest =
                CardPolicyDomainRules.computePolicyDigest(
                        policyId,
                        nextRev,
                        command.algorithmName(),
                        command.libraryPin(),
                        command.targetRetention(),
                        command.policySchemaVersion().trim(),
                        canonicalJson);
        repository.insertReviewPolicy(
                policyId,
                nextRev,
                command.algorithmName(),
                command.libraryPin(),
                command.targetRetention(),
                command.policySchemaVersion().trim(),
                canonicalJson,
                digest,
                command.actorId());
        return repository
                .findReviewPolicy(policyId, nextRev)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created review policy not found: " + policyId));
    }

    @Override
    @Transactional
    public CardVersionView createPrimaryCard(CreateCardDefinitionCommand command) {
        if (command == null
                || command.targetId() == null
                || command.rubricId() == null
                || command.reviewPolicyId() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "CARD_COMMAND_INVALID",
                    "targetId, rubricId, reviewPolicyId, and actorId are required");
        }
        CardPolicyDomainRules.validateDirection(command.directionCode());
        if (repository.existsCardForTargetAndDirection(
                command.targetId(), command.directionCode())) {
            throw new LearningValidationException(
                    "DUPLICATE_PRIMARY_CARD",
                    "Primary card already exists for target: " + command.targetId());
        }
        verifyExactPrimaryTargetAndPins(
                command.targetId(),
                command.targetRevisionNo(),
                command.rubricId(),
                command.rubricRevisionNo(),
                command.reviewPolicyId(),
                command.reviewPolicyRevisionNo());

        UUID cardId = UUID.randomUUID();
        String digest =
                CardPolicyDomainRules.computeCardVersionDigest(
                        cardId,
                        1,
                        command.targetId(),
                        command.targetRevisionNo(),
                        command.rubricId(),
                        command.rubricRevisionNo(),
                        command.reviewPolicyId(),
                        command.reviewPolicyRevisionNo());
        repository.insertCardDefinition(
                cardId, command.targetId(), command.directionCode(), command.actorId());
        repository.insertCardVersion(
                cardId,
                1,
                command.targetId(),
                command.targetRevisionNo(),
                command.rubricId(),
                command.rubricRevisionNo(),
                command.reviewPolicyId(),
                command.reviewPolicyRevisionNo(),
                digest,
                command.actorId());
        return repository
                .findCardVersion(cardId, 1)
                .orElseThrow(
                        () -> new IllegalStateException("Created card not found: " + cardId));
    }

    @Override
    @Transactional
    public CompatibilityDecisionView recordEditorialCompatibility(
            RecordEditorialCompatibilityCommand command) {
        if (command == null
                || command.cardId() == null
                || command.targetId() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "COMPATIBILITY_COMMAND_INVALID",
                    "cardId, targetId, and actorId are required");
        }
        CardPolicyDomainRules.validateCompatibilityDecision(
                command.cardId(),
                command.semanticVersion(),
                command.cardId(),
                command.semanticVersion(),
                command.oldTargetRevisionNo(),
                command.newTargetRevisionNo(),
                CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE,
                command.evidenceRef());

        CardVersionView existingCard =
                repository
                        .findCardVersion(command.cardId(), command.semanticVersion())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "CARD_VERSION_NOT_FOUND",
                                                "Card semantic version not found: "
                                                        + command.cardId()
                                                        + " v"
                                                        + command.semanticVersion()));
        // S1-TL-02: Verify card actually belongs to command.targetId.
        if (!existingCard.targetId().equals(command.targetId())) {
            throw new LearningValidationException(
                    "CARD_TARGET_MISMATCH",
                    "Card "
                            + command.cardId()
                            + " belongs to target "
                            + existingCard.targetId()
                            + ", not "
                            + command.targetId());
        }
        // S1-TL-02: Verify oldTargetRevisionNo matches actual effective pin of card version.
        int effectiveOldRev =
                repository
                        .findEffectiveCardTargetRevision(
                                command.cardId(), command.semanticVersion())
                        .orElse(existingCard.targetRevisionNo());
        if (command.oldTargetRevisionNo() != effectiveOldRev) {
            throw new LearningValidationException(
                    "COMPATIBILITY_OLD_REVISION_MISMATCH",
                    "oldTargetRevisionNo "
                            + command.oldTargetRevisionNo()
                            + " does not match actual effective card target revision "
                            + effectiveOldRev);
        }

        TargetRevisionSemantics oldTargetRev =
                repository
                        .findTargetRevisionSemantics(
                                command.targetId(), command.oldTargetRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_REVISION_NOT_FOUND",
                                                "Old target revision not found"));
        TargetRevisionSemantics newTargetRev =
                repository
                        .findTargetRevisionSemantics(
                                command.targetId(), command.newTargetRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_REVISION_NOT_FOUND",
                                                "New target revision not found"));
        if (!oldTargetRev.wordId().equals(newTargetRev.wordId())) {
            throw new LearningValidationException(
                    "EDITORIAL_REUSE_WORD_CHANGED",
                    "Cannot reuse semanticVersion across different word identities");
        }
        // S1-TL-02: Reject editorial reuse if assessed meaning or canonical reading changed.
        CardPolicyDomainRules.validateEditorialSemanticEquivalence(
                oldTargetRev.senseGlossVi(),
                newTargetRev.senseGlossVi(),
                oldTargetRev.canonicalReading(),
                newTargetRev.canonicalReading());

        UUID decisionId = UUID.randomUUID();
        repository.insertCompatibilityDecision(
                decisionId,
                command.cardId(),
                command.semanticVersion(),
                command.cardId(),
                command.semanticVersion(),
                command.targetId(),
                command.oldTargetRevisionNo(),
                command.newTargetRevisionNo(),
                CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE,
                command.evidenceRef().trim(),
                command.actorId());
        return repository
                .findCompatibilityDecision(decisionId)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created compatibility decision not found: " + decisionId));
    }

    @Override
    @Transactional
    public CardVersionView createIncompatibleSemanticVersion(
            CreateCardSemanticVersionCommand command) {
        if (command == null
                || command.cardId() == null
                || command.targetId() == null
                || command.rubricId() == null
                || command.reviewPolicyId() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "CARD_VERSION_COMMAND_INVALID",
                    "cardId, targetId, rubricId, reviewPolicyId, and actorId are required");
        }
        UUID boundTargetId =
                repository
                        .findCardTargetId(command.cardId())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "CARD_NOT_FOUND",
                                                "Card not found: " + command.cardId()));
        if (!boundTargetId.equals(command.targetId())) {
            throw new LearningValidationException(
                    "CARD_TARGET_MISMATCH",
                    "Card is immutably bound to target " + boundTargetId);
        }
        int priorVersion = repository.latestCardSemanticVersion(command.cardId());
        if (priorVersion <= 0) {
            throw new LearningValidationException(
                    "CARD_VERSION_NOT_FOUND", "No prior semantic version for " + command.cardId());
        }
        CardVersionView priorCard =
                repository
                        .findCardVersion(command.cardId(), priorVersion)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "CARD_VERSION_NOT_FOUND",
                                                "Prior card version missing"));
        // S1-TL-02: Never trust caller-supplied priorTargetRevisionNo without checking actual pin.
        int effectivePriorTargetRev =
                repository
                        .findEffectiveCardTargetRevision(command.cardId(), priorVersion)
                        .orElse(priorCard.targetRevisionNo());
        if (command.priorTargetRevisionNo() != effectivePriorTargetRev) {
            throw new LearningValidationException(
                    "INCOMPATIBLE_PRIOR_REVISION_MISMATCH",
                    "priorTargetRevisionNo "
                            + command.priorTargetRevisionNo()
                            + " does not match actual effective prior card target revision "
                            + effectivePriorTargetRev);
        }
        // S1-TL-02: Incompatible new semantic version must not reuse the exact prior rubric revision.
        if (priorCard.rubricId().equals(command.rubricId())
                && priorCard.rubricRevisionNo() == command.rubricRevisionNo()) {
            throw new LearningValidationException(
                    "INCOMPATIBLE_RUBRIC_REUSE_FORBIDDEN",
                    "INCOMPATIBLE_NEW_VERSION must pin a new rubric revision matching the new target revision");
        }

        int nextVersion = priorVersion + 1;
        CardPolicyDomainRules.validateCompatibilityDecision(
                command.cardId(),
                priorVersion,
                command.cardId(),
                nextVersion,
                effectivePriorTargetRev,
                command.targetRevisionNo(),
                CompatibilityOutcome.INCOMPATIBLE_NEW_VERSION,
                command.compatibilityEvidenceRef());
        verifyExactPrimaryTargetAndPins(
                command.targetId(),
                command.targetRevisionNo(),
                command.rubricId(),
                command.rubricRevisionNo(),
                command.reviewPolicyId(),
                command.reviewPolicyRevisionNo());

        String digest =
                CardPolicyDomainRules.computeCardVersionDigest(
                        command.cardId(),
                        nextVersion,
                        command.targetId(),
                        command.targetRevisionNo(),
                        command.rubricId(),
                        command.rubricRevisionNo(),
                        command.reviewPolicyId(),
                        command.reviewPolicyRevisionNo());
        repository.insertCardVersion(
                command.cardId(),
                nextVersion,
                command.targetId(),
                command.targetRevisionNo(),
                command.rubricId(),
                command.rubricRevisionNo(),
                command.reviewPolicyId(),
                command.reviewPolicyRevisionNo(),
                digest,
                command.actorId());
        repository.insertCompatibilityDecision(
                UUID.randomUUID(),
                command.cardId(),
                priorVersion,
                command.cardId(),
                nextVersion,
                command.targetId(),
                effectivePriorTargetRev,
                command.targetRevisionNo(),
                CompatibilityOutcome.INCOMPATIBLE_NEW_VERSION,
                command.compatibilityEvidenceRef().trim(),
                command.actorId());
        return repository
                .findCardVersion(command.cardId(), nextVersion)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created semantic version not found: " + command.cardId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReviewPolicyView> findReviewPolicy(UUID policyId, int revisionNo) {
        return repository.findReviewPolicy(policyId, revisionNo);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CardVersionView> findCardVersion(UUID cardId, int semanticVersion) {
        return repository.findCardVersion(cardId, semanticVersion);
    }

    private void verifyExactPrimaryTargetAndPins(
            UUID targetId,
            int targetRevisionNo,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo) {
        TargetRevisionSemantics targetSem =
                repository
                        .findTargetRevisionSemantics(targetId, targetRevisionNo)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_REVISION_NOT_FOUND",
                                                "Target revision not found: "
                                                        + targetId
                                                        + " rev "
                                                        + targetRevisionNo));
        if (!targetSem.primary()) {
            throw new LearningValidationException(
                    "CARD_REQUIRES_PRIMARY_TARGET",
                    "M1 primary card may only bind to a primary learning target: " + targetId);
        }
        if (!repository.existsRecognitionRubricRevisionForTargetRevision(
                rubricId, rubricRevisionNo, targetId, targetRevisionNo)) {
            throw new LearningValidationException(
                    "RUBRIC_TARGET_REVISION_MISMATCH",
                    "Rubric revision must match exact targetId, targetRevisionNo, and HANZI_TO_MEANING kind: "
                            + rubricId
                            + " rev "
                            + rubricRevisionNo);
        }
        if (!repository.existsReviewPolicy(reviewPolicyId, reviewPolicyRevisionNo)) {
            throw new LearningValidationException(
                    "REVIEW_POLICY_NOT_FOUND",
                    "Review policy revision not found: "
                            + reviewPolicyId
                            + " rev "
                            + reviewPolicyRevisionNo);
        }
    }
}
