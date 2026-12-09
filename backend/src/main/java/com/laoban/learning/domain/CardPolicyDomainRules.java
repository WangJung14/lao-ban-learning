package com.laoban.learning.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * 09M.02 domain rules for card definitions, semantic versions, compatibility decisions, and typed
 * bounded FSRS-6 21-weight review policy contracts (09M.01 / 09S.02 / DEC09-02 / DEC09-11). Zero
 * FSRS execution on backend; zero invented approved defaults.
 */
public final class CardPolicyDomainRules {
    public static final String PRIMARY_DIRECTION_CODE = "RECOGNIZE_MEANING";
    public static final String APPROVED_ALGORITHM = "FSRS-6";
    public static final String APPROVED_LIBRARY_PIN = "ts-fsrs@5.4.2";
    public static final BigDecimal APPROVED_TARGET_RETENTION = new BigDecimal("0.90");
    public static final int FSRS6_WEIGHT_COUNT = 21;
    public static final int MAX_STEPS = 8;
    public static final int MAX_STEP_MINUTES = 1440;
    public static final int MAX_INTERVAL_DAYS = 36500;
    public static final String APPROVED_DAY_BOUNDARY = "UTC_CALENDAR_DAY";
    private static final BigDecimal MIN_WEIGHT = new BigDecimal("-100");
    private static final BigDecimal MAX_WEIGHT = new BigDecimal("1000");

    public enum CompatibilityOutcome {
        COMPATIBLE_EDITORIAL_REUSE,
        INCOMPATIBLE_NEW_VERSION
    }

    /**
     * Typed bounded FSRS-6 scheduling policy document matching 09M.01 / DEC09-11. All fields must
     * be explicitly supplied and validated; incomplete or unknown policy payloads are rejected.
     */
    public record Fsrs6PolicyDocument(
            String modelVersion,
            String weightsId,
            List<BigDecimal> weights,
            boolean enableFuzz,
            boolean enableShortTerm,
            List<Integer> learningStepsMinutes,
            List<Integer> relearningStepsMinutes,
            int maximumIntervalDays,
            String dayBoundaryConvention) {}

    private CardPolicyDomainRules() {}

    public static void validateReviewPolicy(
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            Fsrs6PolicyDocument policyDocument) {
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
        if (policySchemaVersion == null
                || policySchemaVersion.isBlank()
                || policySchemaVersion.trim().length() > 32) {
            throw new LearningValidationException(
                    "POLICY_SCHEMA_VERSION_REQUIRED",
                    "policySchemaVersion must be 1..32 non-blank characters");
        }
        QuizRubricDomainRules.validateSafeText(policySchemaVersion, "policySchemaVersion", 32);
        validatePolicyDocument(policyDocument);
    }

    public static void validatePolicyDocument(Fsrs6PolicyDocument doc) {
        if (doc == null) {
            throw new LearningValidationException(
                    "POLICY_DOCUMENT_REQUIRED", "Typed Fsrs6PolicyDocument is required");
        }
        if (!APPROVED_ALGORITHM.equals(doc.modelVersion())) {
            throw new LearningValidationException(
                    "POLICY_MODEL_VERSION_INVALID",
                    "Fsrs6PolicyDocument.modelVersion must equal FSRS-6");
        }
        if (doc.weightsId() == null || doc.weightsId().isBlank()) {
            throw new LearningValidationException(
                    "POLICY_WEIGHTS_ID_REQUIRED", "Fsrs6PolicyDocument.weightsId is required");
        }
        QuizRubricDomainRules.validateSafeText(doc.weightsId(), "weightsId", 128);
        if (doc.weights() == null || doc.weights().size() != FSRS6_WEIGHT_COUNT) {
            throw new LearningValidationException(
                    "POLICY_WEIGHTS_COUNT_INVALID",
                    "FSRS-6 policy requires exactly 21 finite weights");
        }
        for (int i = 0; i < doc.weights().size(); i++) {
            BigDecimal w = doc.weights().get(i);
            if (w == null || w.compareTo(MIN_WEIGHT) < 0 || w.compareTo(MAX_WEIGHT) > 0) {
                throw new LearningValidationException(
                        "POLICY_WEIGHT_OUT_OF_BOUNDS",
                        "FSRS-6 weight at index " + i + " is null or out of finite bounds");
            }
        }
        // FSRS-6 decay parameter w20 must be strictly positive (09M.01 §3: d = w20 > 0).
        if (doc.weights().get(20).compareTo(BigDecimal.ZERO) <= 0) {
            throw new LearningValidationException(
                    "POLICY_DECAY_NON_POSITIVE",
                    "FSRS-6 decay parameter w20 must be strictly positive");
        }
        validateStepList(doc.learningStepsMinutes(), "learningStepsMinutes");
        validateStepList(doc.relearningStepsMinutes(), "relearningStepsMinutes");
        if (doc.maximumIntervalDays() < 1 || doc.maximumIntervalDays() > MAX_INTERVAL_DAYS) {
            throw new LearningValidationException(
                    "POLICY_MAX_INTERVAL_INVALID",
                    "maximumIntervalDays must be within 1.." + MAX_INTERVAL_DAYS);
        }
        if (!APPROVED_DAY_BOUNDARY.equals(doc.dayBoundaryConvention())) {
            throw new LearningValidationException(
                    "POLICY_DAY_BOUNDARY_INVALID",
                    "dayBoundaryConvention must be " + APPROVED_DAY_BOUNDARY);
        }
    }

    private static void validateStepList(List<Integer> steps, String fieldName) {
        if (steps == null || steps.isEmpty() || steps.size() > MAX_STEPS) {
            throw new LearningValidationException(
                    "POLICY_STEPS_INVALID",
                    fieldName + " must contain between 1 and " + MAX_STEPS + " step entries");
        }
        for (Integer step : steps) {
            if (step == null || step < 1 || step > MAX_STEP_MINUTES) {
                throw new LearningValidationException(
                        "POLICY_STEP_OUT_OF_BOUNDS",
                        fieldName + " entries must be within 1.." + MAX_STEP_MINUTES + " minutes");
            }
        }
    }

    /**
     * Deterministic pure-Java JSON serialization for typed Fsrs6PolicyDocument (zero Jackson).
     */
    public static String toCanonicalPolicyJson(Fsrs6PolicyDocument doc) {
        validatePolicyDocument(doc);
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"modelVersion\":\"")
                .append(escapeJson(doc.modelVersion()))
                .append("\",\"weightsId\":\"")
                .append(escapeJson(doc.weightsId().trim()))
                .append("\",\"weights\":[");
        for (int i = 0; i < doc.weights().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(doc.weights().get(i).stripTrailingZeros().toPlainString());
        }
        sb.append("],\"enableFuzz\":")
                .append(doc.enableFuzz())
                .append(",\"enableShortTerm\":")
                .append(doc.enableShortTerm())
                .append(",\"learningStepsMinutes\":[");
        appendIntList(sb, doc.learningStepsMinutes());
        sb.append("],\"relearningStepsMinutes\":[");
        appendIntList(sb, doc.relearningStepsMinutes());
        sb.append("],\"maximumIntervalDays\":")
                .append(doc.maximumIntervalDays())
                .append(",\"dayBoundaryConvention\":\"")
                .append(escapeJson(doc.dayBoundaryConvention()))
                .append("\"}");
        return sb.toString();
    }

    private static void appendIntList(StringBuilder sb, List<Integer> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(values.get(i));
        }
    }

    private static String escapeJson(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' || ch == '"') {
                out.append('\\');
            }
            out.append(ch);
        }
        return out.toString();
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
        } else {
            if (newSemanticVersion <= oldSemanticVersion) {
                throw new LearningValidationException(
                        "INCOMPATIBLE_REQUIRES_NEW_VERSION",
                        "INCOMPATIBLE_NEW_VERSION must allocate a strictly newer semanticVersion");
            }
            if (newTargetRevisionNo <= oldTargetRevisionNo) {
                throw new LearningValidationException(
                        "INCOMPATIBLE_REQUIRES_NEWER_TARGET_REV",
                        "INCOMPATIBLE_NEW_VERSION requires a strictly newer target revision");
            }
        }
    }

    /**
     * S1-TL-02: Editorial reuse may preserve semanticVersion ONLY when assessed meaning and
     * canonical reading are unchanged (editorial-only change such as context note / provenance).
     */
    public static void validateEditorialSemanticEquivalence(
            String oldSenseGlossVi,
            String newSenseGlossVi,
            String oldCanonicalReading,
            String newCanonicalReading) {
        String oldGlossKey = PinyinNormalizer.normalizeGlossKey(oldSenseGlossVi);
        String newGlossKey = PinyinNormalizer.normalizeGlossKey(newSenseGlossVi);
        if (!oldGlossKey.equals(newGlossKey)) {
            throw new LearningValidationException(
                    "EDITORIAL_REUSE_MEANING_CHANGED",
                    "Cannot reuse card semanticVersion when senseGlossVi changed; create INCOMPATIBLE_NEW_VERSION");
        }
        if (!oldCanonicalReading.equals(newCanonicalReading)) {
            throw new LearningValidationException(
                    "EDITORIAL_REUSE_READING_CHANGED",
                    "Cannot reuse card semanticVersion when canonicalReading changed; create INCOMPATIBLE_NEW_VERSION");
        }
    }

    public static String computePolicyDigest(
            UUID policyId,
            int revisionNo,
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            String canonicalPolicyJson) {
        return CanonicalDigest.sha256Hex(
                List.of(
                        "09M.02-policy-v2",
                        policyId.toString(),
                        Integer.toString(revisionNo),
                        algorithmName,
                        libraryPin,
                        targetRetention.toPlainString(),
                        policySchemaVersion,
                        canonicalPolicyJson));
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
