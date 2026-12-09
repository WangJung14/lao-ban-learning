package com.laoban.learning.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * 09M.02 domain rules for card definitions, semantic versions, compatibility decisions, and
 * versioned review policy contracts (DEC09-02 & DEC09-11). Zero FSRS execution on backend.
 */
public final class CardPolicyDomainRules {
    public static final String PRIMARY_DIRECTION_CODE = "RECOGNIZE_MEANING";
    public static final String APPROVED_ALGORITHM = "FSRS-6";
    public static final String APPROVED_LIBRARY_PIN = "ts-fsrs@5.4.2";
    public static final BigDecimal APPROVED_TARGET_RETENTION = new BigDecimal("0.90");

    public enum CompatibilityOutcome {
        COMPATIBLE_EDITORIAL_REUSE,
        INCOMPATIBLE_NEW_VERSION
    }

    private CardPolicyDomainRules() {}

    public static void validateReviewPolicy(
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            String policyDocumentJson) {
        if (!APPROVED_ALGORITHM.equals(algorithmName)) {
            throw new LearningValidationException(
                    "POLICY_ALGORITHM_UNAPPROVED",
                    "Only PO-approved DEC09-11 algorithm FSRS-6 is allowed");
        }
        if (!APPROVED_LIBRARY_PIN.equals(libraryPin)) {
            throw new LearningValidationException(
                    "POLICY_LIBRARY_UNAPPROVED",
                    "Only PO-approved DEC09-11 pin ts-fsrs@5.4.2 is allowed");
        }
        if (targetRetention == null || targetRetention.compareTo(APPROVED_TARGET_RETENTION) != 0) {
            throw new LearningValidationException(
                    "POLICY_RETENTION_UNAPPROVED",
                    "Only PO-approved DEC09-11 target retention 0.90 is allowed");
        }
        if (policySchemaVersion == null || policySchemaVersion.isBlank()) {
            throw new LearningValidationException(
                    "POLICY_SCHEMA_VERSION_REQUIRED", "policySchemaVersion is required");
        }
        if (policyDocumentJson == null || policyDocumentJson.isBlank()) {
            throw new LearningValidationException(
                    "POLICY_DOCUMENT_REQUIRED", "policyDocumentJson is required");
        }
        QuizRubricDomainRules.rejectExecutablePayload(policyDocumentJson, "policyDocument");
    }

    public static void validateDirection(String directionCode) {
        if (!PRIMARY_DIRECTION_CODE.equals(directionCode)) {
            throw new LearningValidationException(
                    "CARD_DIRECTION_UNAPPROVED",
                    "M1 DEC09-02 allows only primary direction RECOGNIZE_MEANING");
        }
    }

    public static void validateCompatibilityDecision(
            UUID oldCardId,
            int oldSemanticVersion,
            UUID newCardId,
            int newSemanticVersion,
            int oldTargetRevisionNo,
            int newTargetRevisionNo,
            CompatibilityOutcome outcome,
            String evidenceRef) {
        if (outcome == null) {
            throw new LearningValidationException(
                    "COMPATIBILITY_OUTCOME_REQUIRED", "Compatibility outcome is required");
        }
        TargetDomainRules.validateProvenanceRef(evidenceRef);
        if (!oldCardId.equals(newCardId)) {
            throw new LearningValidationException(
                    "COMPATIBILITY_CARD_MISMATCH",
                    "Compatibility decision must reference the same stable cardId");
        }
        if (outcome == CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE) {
            if (oldSemanticVersion != newSemanticVersion) {
                throw new LearningValidationException(
                        "COMPATIBLE_MUST_PRESERVE_VERSION",
                        "COMPATIBLE_EDITORIAL_REUSE must preserve exact semanticVersion");
            }
            if (newTargetRevisionNo <= oldTargetRevisionNo) {
                throw new LearningValidationException(
                        "COMPATIBLE_REQUIRES_NEWER_TARGET_REV",
                        "COMPATIBLE_EDITORIAL_REUSE requires a newer target revision");
            }
        } else if (newSemanticVersion <= oldSemanticVersion) {
            throw new LearningValidationException(
                    "INCOMPATIBLE_REQUIRES_NEW_VERSION",
                    "INCOMPATIBLE_NEW_VERSION must allocate a strictly newer semanticVersion");
        }
    }

    public static String computePolicyDigest(
            UUID policyId,
            int revisionNo,
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            String policyDocumentJson) {
        return CanonicalDigest.sha256Hex(
                List.of(
                        "09M.02-policy-v1",
                        policyId.toString(),
                        Integer.toString(revisionNo),
                        algorithmName,
                        libraryPin,
                        targetRetention.toPlainString(),
                        policySchemaVersion,
                        policyDocumentJson));
    }

    public static String computeCardVersionDigest(
            UUID cardId,
            int semanticVersion,
            UUID targetId,
            int targetRevisionNo,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo) {
        return CanonicalDigest.sha256Hex(
                List.of(
                        "09M.02-card-version-v1",
                        cardId.toString(),
                        Integer.toString(semanticVersion),
                        targetId.toString(),
                        Integer.toString(targetRevisionNo),
                        rubricId.toString(),
                        Integer.toString(rubricRevisionNo),
                        reviewPolicyId.toString(),
                        Integer.toString(reviewPolicyRevisionNo)));
    }
}
