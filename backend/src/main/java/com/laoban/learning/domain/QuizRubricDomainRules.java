package com.laoban.learning.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 09K.02 domain rules for the four M1 quiz kinds, closed option bundles, answer normalization
 * collision checks, and executable-payload rejection.
 */
public final class QuizRubricDomainRules {
    public enum QuestionKind {
        HANZI_TO_MEANING,
        MEANING_TO_HANZI,
        HANZI_TO_PINYIN,
        AUDIO_TO_HANZI
    }

    private static final Pattern EXECUTABLE_PAYLOAD_PATTERN =
            Pattern.compile(
                    "(?i)(<\\s*script\\b|javascript\\s*:|\\beval\\s*\\(|\\bnew\\s+Function\\b|\\b__proto__\\b)");

    private QuizRubricDomainRules() {}

    public static void rejectExecutablePayload(String value, String fieldName) {
        if (value != null && EXECUTABLE_PAYLOAD_PATTERN.matcher(value).find()) {
            throw new LearningValidationException(
                    "EXECUTABLE_PAYLOAD_REJECTED",
                    "Executable or script payload rejected in field: " + fieldName);
        }
    }

    public static void validateRubricPayload(
            QuestionKind kind,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId) {
        if (kind == null) {
            throw new LearningValidationException(
                    "QUIZ_KIND_REQUIRED", "Question kind is required");
        }
        if (kind == QuestionKind.AUDIO_TO_HANZI && audioAssetId == null) {
            throw new LearningValidationException(
                    "QUIZ_AUDIO_REQUIRED",
                    "AUDIO_TO_HANZI rubric requires an exact pinned audioAssetId");
        }
        if (kind != QuestionKind.AUDIO_TO_HANZI && audioAssetId != null) {
            throw new LearningValidationException(
                    "QUIZ_UNEXPECTED_AUDIO",
                    "Only AUDIO_TO_HANZI rubric may pin audioAssetId");
        }
        if (acceptedAnswers == null || acceptedAnswers.isEmpty()) {
            throw new LearningValidationException(
                    "QUIZ_ACCEPTED_ANSWERS_EMPTY",
                    "acceptedAnswers must contain at least one entry");
        }
        if (optionsBundle == null || optionsBundle.size() < 2 || optionsBundle.size() > 4) {
            throw new LearningValidationException(
                    "QUIZ_OPTION_BUNDLE_SIZE",
                    "M1 closed option bundle must contain between 2 and 4 options");
        }

        Set<String> normalizedAccepted = new HashSet<>();
        for (String answer : acceptedAnswers) {
            rejectExecutablePayload(answer, "acceptedAnswers");
            String key = normalizeChoiceKey(kind, answer);
            if (!normalizedAccepted.add(key)) {
                throw new LearningValidationException(
                        "QUIZ_DUPLICATE_ACCEPTED",
                        "Duplicate normalized accepted answer: " + answer);
            }
        }

        Set<String> normalizedOptions = new HashSet<>();
        int matchingAcceptedOptions = 0;
        for (String option : optionsBundle) {
            rejectExecutablePayload(option, "optionsBundle");
            String key = normalizeChoiceKey(kind, option);
            if (!normalizedOptions.add(key)) {
                throw new LearningValidationException(
                        "QUIZ_OPTION_COLLISION",
                        "Normalized option collision detected: " + option);
            }
            if (normalizedAccepted.contains(key)) {
                matchingAcceptedOptions++;
            }
        }
        if (matchingAcceptedOptions != 1) {
            throw new LearningValidationException(
                    "QUIZ_AMBIGUOUS_OPTIONS",
                    "Single-select option bundle must match exactly 1 accepted answer, found "
                            + matchingAcceptedOptions);
        }
    }

    public static String normalizeChoiceKey(QuestionKind kind, String value) {
        if (value == null || value.isBlank()) {
            throw new LearningValidationException(
                    "QUIZ_OPTION_BLANK", "Quiz choice or answer must not be blank");
        }
        return switch (kind) {
            case HANZI_TO_PINYIN -> PinyinNormalizer.canonicalKey(value);
            case HANZI_TO_MEANING -> PinyinNormalizer.normalizeGlossKey(value);
            case MEANING_TO_HANZI, AUDIO_TO_HANZI ->
                    Normalizer.normalize(value.trim(), Normalizer.Form.NFC);
        };
    }

    public static String computeRubricSemanticDigest(
            UUID rubricId,
            UUID targetId,
            int targetRevisionNo,
            QuestionKind kind,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId) {
        List<String> parts = new ArrayList<>();
        parts.add("09K.02-rubric-v1");
        parts.add(rubricId.toString());
        parts.add(targetId.toString());
        parts.add(Integer.toString(targetRevisionNo));
        parts.add(kind.name());
        parts.add(PinyinNormalizer.VERSION);
        parts.add(audioAssetId == null ? "" : audioAssetId.toString());
        for (String answer : acceptedAnswers) {
            parts.add("A:" + normalizeChoiceKey(kind, answer));
        }
        for (String option : optionsBundle) {
            parts.add("O:" + normalizeChoiceKey(kind, option));
        }
        return CanonicalDigest.sha256Hex(parts);
    }

    public static String computeTemplateDigest(
            UUID templateId,
            QuestionKind kind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson) {
        rejectExecutablePayload(stimulusContractJson, "stimulusContract");
        rejectExecutablePayload(distractorPolicyJson, "distractorPolicy");
        return CanonicalDigest.sha256Hex(
                List.of(
                        "09K.02-template-v1",
                        templateId.toString(),
                        "M1_PRACTICE",
                        kind.name(),
                        generatorVersion,
                        rubricId.toString(),
                        Integer.toString(rubricRevisionNo),
                        stimulusContractJson,
                        distractorPolicyJson));
    }
}
