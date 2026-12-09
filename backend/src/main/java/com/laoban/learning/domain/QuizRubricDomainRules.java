package com.laoban.learning.domain;

import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.PinyinNormalizer.NotationMode;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 09K.02 domain rules for the four M1 single-select quiz kinds, typed bounded stimulus/distractor
 * contracts, target answer/cue compatibility verification, and strict rejection of executable or
 * unsafe payloads (09K.01 / 09G.01).
 */
public final class QuizRubricDomainRules {
    public enum QuestionKind {
        HANZI_TO_MEANING,
        MEANING_TO_HANZI,
        HANZI_TO_PINYIN,
        AUDIO_TO_HANZI
    }

    public enum StimulusPromptKind {
        HANZI_TEXT,
        MEANING_TEXT,
        AUDIO_CLIP
    }

    public static final String CLOSED_REVIEWED_BUNDLE_MODE = "CLOSED_REVIEWED_BUNDLE";
    public static final int MAX_ACCEPTED_ANSWERS = 64;

    /**
     * Typed bounded stimulus contract replacing unvalidated JSON strings (S1-TL-03).
     */
    public record StimulusContract(
            StimulusPromptKind promptKind,
            String cueText,
            String contextRef,
            ReadingRole readingRole,
            String reviewEvidenceRef) {}

    /**
     * Typed bounded distractor policy replacing unvalidated JSON strings (S1-TL-03).
     */
    public record DistractorPolicy(
            String bundleMode,
            int minOptions,
            int maxOptions,
            boolean learnedPoolOnly,
            String cueCompatibilityEvidenceRef) {}

    private static final Pattern EXECUTABLE_PAYLOAD_PATTERN =
            Pattern.compile(
                    "(?i)(<\\s*script\\b|javascript\\s*:|data\\s*:\\s*text/html|\\beval\\s*\\(|\\bnew\\s+Function\\b|\\b__proto__\\b|\\bon[a-z]+\\s*=)");

    private QuizRubricDomainRules() {}

    public static void validateSafeText(String value, String fieldName, int maxCodepoints) {
        if (value == null) {
            return;
        }
        if (value.codePointCount(0, value.length()) > maxCodepoints) {
            throw new LearningValidationException(
                    "FIELD_LENGTH_EXCEEDED",
                    fieldName + " exceeds max " + maxCodepoints + " codepoints");
        }
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT) {
                throw new LearningValidationException(
                        "UNSAFE_CONTROL_CHARACTER",
                        "Control or format character rejected in field: " + fieldName);
            }
            if (cp == '<' || cp == '>') {
                throw new LearningValidationException(
                        "EXECUTABLE_PAYLOAD_REJECTED",
                        "HTML/angle-bracket markup rejected in field: " + fieldName);
            }
            i += Character.charCount(cp);
        }
        if (EXECUTABLE_PAYLOAD_PATTERN.matcher(value).find()) {
            throw new LearningValidationException(
                    "EXECUTABLE_PAYLOAD_REJECTED",
                    "Executable or script payload rejected in field: " + fieldName);
        }
    }

    public static void validateRubricPayload(
            QuestionKind kind,
            String targetWordHanzi,
            String targetSenseGlossVi,
            String targetCanonicalReading,
            NotationMode pinyinNotationMode,
            ReadingRole readingRole,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId) {
        if (kind == null) {
            throw new LearningValidationException(
                    "QUIZ_KIND_REQUIRED", "Question kind is required");
        }
        if (targetWordHanzi == null
                || targetWordHanzi.isBlank()
                || targetSenseGlossVi == null
                || targetSenseGlossVi.isBlank()
                || targetCanonicalReading == null
                || targetCanonicalReading.isBlank()) {
            throw new LearningValidationException(
                    "TARGET_SNAPSHOT_INCOMPLETE",
                    "Authoritative target Hanzi, gloss, and reading are required for rubric validation");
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
        if (kind == QuestionKind.HANZI_TO_PINYIN) {
            if (pinyinNotationMode == null) {
                throw new LearningValidationException(
                        "PINYIN_MODE_REQUIRED",
                        "HANZI_TO_PINYIN rubric requires explicit NotationMode");
            }
            if (readingRole == null) {
                throw new LearningValidationException(
                        "READING_ROLE_REQUIRED",
                        "HANZI_TO_PINYIN rubric requires explicit ReadingRole");
            }
        }
        if (acceptedAnswers == null
                || acceptedAnswers.isEmpty()
                || acceptedAnswers.size() > MAX_ACCEPTED_ANSWERS) {
            throw new LearningValidationException(
                    "QUIZ_ACCEPTED_ANSWERS_BOUNDS",
                    "acceptedAnswers must contain between 1 and " + MAX_ACCEPTED_ANSWERS + " entries");
        }
        if (optionsBundle == null || optionsBundle.size() < 2 || optionsBundle.size() > 4) {
            throw new LearningValidationException(
                    "QUIZ_OPTION_BUNDLE_SIZE",
                    "M1 closed option bundle must contain between 2 and 4 options");
        }

        Set<String> normalizedAccepted = new HashSet<>();
        for (String answer : acceptedAnswers) {
            validateSafeText(answer, "acceptedAnswers", 256);
            String key = normalizeChoiceKey(kind, answer, pinyinNotationMode);
            if (!normalizedAccepted.add(key)) {
                throw new LearningValidationException(
                        "QUIZ_DUPLICATE_ACCEPTED",
                        "Duplicate normalized accepted answer: " + answer);
            }
        }

        verifyTargetAnswerCompatibility(
                kind,
                targetWordHanzi,
                targetSenseGlossVi,
                targetCanonicalReading,
                readingRole,
                normalizedAccepted);

        Set<String> normalizedOptions = new HashSet<>();
        Set<String> visibleOptions = new HashSet<>();
        int matchingAcceptedOptions = 0;
        for (String option : optionsBundle) {
            validateSafeText(option, "optionsBundle", 256);
            String visible = Normalizer.normalize(option.trim(), Normalizer.Form.NFC);
            if (!visibleOptions.add(visible)) {
                throw new LearningValidationException(
                        "DUPLICATE_VISIBLE_OPTION",
                        "Duplicate visible option detected: " + option);
            }
            String key = normalizeChoiceKey(kind, option, pinyinNotationMode);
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

    private static void verifyTargetAnswerCompatibility(
            QuestionKind kind,
            String targetWordHanzi,
            String targetSenseGlossVi,
            String targetCanonicalReading,
            ReadingRole readingRole,
            Set<String> normalizedAccepted) {
        switch (kind) {
            case HANZI_TO_MEANING -> {
                String expectedGloss = PinyinNormalizer.normalizeGlossKey(targetSenseGlossVi);
                if (!normalizedAccepted.contains(expectedGloss)) {
                    throw new LearningValidationException(
                            "QUIZ_WRONG_TARGET_ANSWER",
                            "HANZI_TO_MEANING acceptedAnswers must include the pinned target senseGlossVi");
                }
            }
            case MEANING_TO_HANZI, AUDIO_TO_HANZI -> {
                String expectedHanzi = Normalizer.normalize(targetWordHanzi.trim(), Normalizer.Form.NFC);
                if (!normalizedAccepted.contains(expectedHanzi)) {
                    throw new LearningValidationException(
                            "QUIZ_WRONG_TARGET_ANSWER",
                            kind + " acceptedAnswers must include the pinned target word Hanzi");
                }
            }
            case HANZI_TO_PINYIN -> {
                if (readingRole == ReadingRole.LEXICAL) {
                    if (!normalizedAccepted.contains(targetCanonicalReading)) {
                        throw new LearningValidationException(
                                "QUIZ_WRONG_TARGET_ANSWER",
                                "LEXICAL HANZI_TO_PINYIN acceptedAnswers must include pinned target canonicalReading");
                    }
                }
            }
        }
    }

    public static void validateTemplateContracts(
            QuestionKind kind,
            String targetWordHanzi,
            String targetCanonicalReading,
            StimulusContract stimulus,
            DistractorPolicy distractorPolicy) {
        if (kind == null) {
            throw new LearningValidationException(
                    "QUIZ_KIND_REQUIRED", "Question kind is required");
        }
        if (stimulus == null) {
            throw new LearningValidationException(
                    "STIMULUS_CONTRACT_REQUIRED", "Typed StimulusContract is required");
        }
        if (distractorPolicy == null) {
            throw new LearningValidationException(
                    "DISTRACTOR_POLICY_REQUIRED", "Typed DistractorPolicy is required");
        }
        if (stimulus.promptKind() == null) {
            throw new LearningValidationException(
                    "STIMULUS_PROMPT_KIND_REQUIRED", "stimulus.promptKind is required");
        }
        if (stimulus.cueText() == null || stimulus.cueText().isBlank()) {
            throw new LearningValidationException(
                    "STIMULUS_CUE_TEXT_REQUIRED", "stimulus.cueText is required");
        }
        validateSafeText(stimulus.cueText(), "stimulus.cueText", 300);
        if (stimulus.contextRef() != null && !stimulus.contextRef().isBlank()) {
            validateSafeText(stimulus.contextRef(), "stimulus.contextRef", 256);
        }
        TargetDomainRules.validateProvenanceRef(stimulus.reviewEvidenceRef());

        String normalizedHanzi = Normalizer.normalize(targetWordHanzi.trim(), Normalizer.Form.NFC);
        String normalizedCue = Normalizer.normalize(stimulus.cueText().trim(), Normalizer.Form.NFC);
        switch (kind) {
            case HANZI_TO_MEANING -> {
                if (stimulus.promptKind() != StimulusPromptKind.HANZI_TEXT) {
                    throw new LearningValidationException(
                            "STIMULUS_PROMPT_KIND_MISMATCH",
                            "HANZI_TO_MEANING requires HANZI_TEXT promptKind");
                }
                if (!normalizedCue.contains(normalizedHanzi)) {
                    throw new LearningValidationException(
                            "STIMULUS_CUE_TARGET_MISMATCH",
                            "HANZI_TO_MEANING cueText must display the pinned target Hanzi");
                }
            }
            case HANZI_TO_PINYIN -> {
                if (stimulus.promptKind() != StimulusPromptKind.HANZI_TEXT) {
                    throw new LearningValidationException(
                            "STIMULUS_PROMPT_KIND_MISMATCH",
                            "HANZI_TO_PINYIN requires HANZI_TEXT promptKind");
                }
                if (stimulus.readingRole() == null) {
                    throw new LearningValidationException(
                            "STIMULUS_READING_ROLE_REQUIRED",
                            "HANZI_TO_PINYIN stimulus requires explicit readingRole");
                }
                if (!normalizedCue.contains(normalizedHanzi)) {
                    throw new LearningValidationException(
                            "STIMULUS_CUE_TARGET_MISMATCH",
                            "HANZI_TO_PINYIN cueText must display the pinned target Hanzi");
                }
            }
            case MEANING_TO_HANZI -> {
                if (stimulus.promptKind() != StimulusPromptKind.MEANING_TEXT) {
                    throw new LearningValidationException(
                            "STIMULUS_PROMPT_KIND_MISMATCH",
                            "MEANING_TO_HANZI requires MEANING_TEXT promptKind");
                }
                if (normalizedCue.contains(normalizedHanzi)) {
                    throw new LearningValidationException(
                            "ANSWER_LEAK",
                            "MEANING_TO_HANZI cueText must not reveal target Hanzi");
                }
            }
            case AUDIO_TO_HANZI -> {
                if (stimulus.promptKind() != StimulusPromptKind.AUDIO_CLIP) {
                    throw new LearningValidationException(
                            "STIMULUS_PROMPT_KIND_MISMATCH",
                            "AUDIO_TO_HANZI requires AUDIO_CLIP promptKind");
                }
                if (stimulus.readingRole() == null) {
                    throw new LearningValidationException(
                            "STIMULUS_READING_ROLE_REQUIRED",
                            "AUDIO_TO_HANZI stimulus requires explicit readingRole");
                }
                if (normalizedCue.contains(normalizedHanzi)
                        || normalizedCue.toLowerCase(java.util.Locale.ROOT)
                                .contains(
                                        Normalizer.normalize(
                                                        targetCanonicalReading.trim(),
                                                        Normalizer.Form.NFC)
                                                .toLowerCase(java.util.Locale.ROOT))) {
                    throw new LearningValidationException(
                            "ANSWER_LEAK",
                            "AUDIO_TO_HANZI neutral playback label must not leak target Hanzi or Pinyin");
                }
            }
        }

        if (!CLOSED_REVIEWED_BUNDLE_MODE.equals(distractorPolicy.bundleMode())) {
            throw new LearningValidationException(
                    "DISTRACTOR_MODE_UNAPPROVED",
                    "M1 distractorPolicy.bundleMode must be " + CLOSED_REVIEWED_BUNDLE_MODE);
        }
        if (distractorPolicy.minOptions() < 2
                || distractorPolicy.maxOptions() > 4
                || distractorPolicy.minOptions() > distractorPolicy.maxOptions()) {
            throw new LearningValidationException(
                    "DISTRACTOR_OPTION_BOUNDS_INVALID",
                    "M1 distractorPolicy option bounds must satisfy 2 <= minOptions <= maxOptions <= 4");
        }
        TargetDomainRules.validateProvenanceRef(distractorPolicy.cueCompatibilityEvidenceRef());
    }

    public static String toCanonicalStimulusJson(StimulusContract stimulus) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"promptKind\":\"")
                .append(stimulus.promptKind().name())
                .append("\",\"cueText\":\"")
                .append(escapeJson(Normalizer.normalize(stimulus.cueText().trim(), Normalizer.Form.NFC)))
                .append("\",\"contextRef\":\"")
                .append(
                        escapeJson(
                                stimulus.contextRef() == null
                                        ? ""
                                        : stimulus.contextRef().trim()))
                .append("\",\"readingRole\":\"")
                .append(stimulus.readingRole() == null ? "" : stimulus.readingRole().name())
                .append("\",\"reviewEvidenceRef\":\"")
                .append(escapeJson(stimulus.reviewEvidenceRef().trim()))
                .append("\"}");
        return sb.toString();
    }

    public static String toCanonicalDistractorPolicyJson(DistractorPolicy policy) {
        return "{\"bundleMode\":\""
                + escapeJson(policy.bundleMode())
                + "\",\"minOptions\":"
                + policy.minOptions()
                + ",\"maxOptions\":"
                + policy.maxOptions()
                + ",\"learnedPoolOnly\":"
                + policy.learnedPoolOnly()
                + ",\"cueCompatibilityEvidenceRef\":\""
                + escapeJson(policy.cueCompatibilityEvidenceRef().trim())
                + "\"}";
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

    public static String normalizeChoiceKey(
            QuestionKind kind, String value, NotationMode pinyinNotationMode) {
        if (value == null || value.isBlank()) {
            throw new LearningValidationException(
                    "QUIZ_OPTION_BLANK", "Quiz choice or answer must not be blank");
        }
        return switch (kind) {
            case HANZI_TO_PINYIN -> PinyinNormalizer.canonicalKey(value, pinyinNotationMode);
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
            NotationMode pinyinNotationMode,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId) {
        List<String> parts = new ArrayList<>();
        parts.add("09K.02-rubric-v2");
        parts.add(rubricId.toString());
        parts.add(targetId.toString());
        parts.add(Integer.toString(targetRevisionNo));
        parts.add(kind.name());
        parts.add(PinyinNormalizer.VERSION);
        parts.add(audioAssetId == null ? "" : audioAssetId.toString());
        for (String answer : acceptedAnswers) {
            parts.add("A:" + normalizeChoiceKey(kind, answer, pinyinNotationMode));
        }
        for (String option : optionsBundle) {
            parts.add("O:" + normalizeChoiceKey(kind, option, pinyinNotationMode));
        }
        return CanonicalDigest.sha256Hex(parts);
    }

    public static String computeTemplateDigest(
            UUID templateId,
            QuestionKind kind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String canonicalStimulusJson,
            String canonicalDistractorPolicyJson) {
        return CanonicalDigest.sha256Hex(
                List.of(
                        "09K.02-template-v2",
                        templateId.toString(),
                        "M1_PRACTICE",
                        kind.name(),
                        generatorVersion,
                        rubricId.toString(),
                        Integer.toString(rubricRevisionNo),
                        canonicalStimulusJson,
                        canonicalDistractorPolicyJson));
    }
}
