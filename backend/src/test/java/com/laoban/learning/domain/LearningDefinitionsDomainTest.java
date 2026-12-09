package com.laoban.learning.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

class LearningDefinitionsDomainTest {
    @Test
    void pinyinNormalizerPreservesTonesUmlautAndErhuaAndRejectsUnsafeInputs() {
        assertThat(PinyinNormalizer.canonicalKey("lǜ")).isEqualTo("lü:4");
        assertThat(PinyinNormalizer.canonicalKey("lv4")).isEqualTo("lü:4");
        assertThat(PinyinNormalizer.canonicalKey("lù")).isEqualTo("lu:4");
        assertThat(PinyinNormalizer.canonicalKey("lǜ"))
                .isNotEqualTo(PinyinNormalizer.canonicalKey("lù"));

        // Attached Erhua (#ERHUA) never collides with independent 'er'.
        assertThat(PinyinNormalizer.canonicalKey("huār")).isEqualTo("hua#ERHUA:1");
        assertThat(PinyinNormalizer.canonicalKey("ér")).isEqualTo("er:2");
        assertThat(PinyinNormalizer.canonicalKey("èr"))
                .isNotEqualTo(PinyinNormalizer.canonicalKey("ēr"));

        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("nǐ hao3"))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("Mixed");
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("nǐ\u202Ehǎo"))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("Unsafe");
    }

    @Test
    void quizRubricRulesRejectCollisionsExecutablePayloadsAndMissingAudio() {
        UUID audioId = UUID.randomUUID();
        QuizRubricDomainRules.validateRubricPayload(
                QuestionKind.HANZI_TO_PINYIN,
                List.of("lǜ"),
                List.of("lǜ", "lù", "nǚ", "nǔ"),
                null);
        QuizRubricDomainRules.validateRubricPayload(
                QuestionKind.AUDIO_TO_HANZI,
                List.of("学"),
                List.of("学", "习", "生", "师"),
                audioId);

        // Collision between marked and numbered equivalent Pinyin must be rejected.
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateRubricPayload(
                                        QuestionKind.HANZI_TO_PINYIN,
                                        List.of("lǜ"),
                                        List.of("lǜ", "lv4", "nǚ"),
                                        null))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("collision");

        // Executable payload must be rejected.
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateRubricPayload(
                                        QuestionKind.HANZI_TO_MEANING,
                                        List.of("học tập"),
                                        List.of("học tập", "<script>alert(1)</script>"),
                                        null))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("Executable");

        // AUDIO_TO_HANZI without audioAssetId must be rejected.
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateRubricPayload(
                                        QuestionKind.AUDIO_TO_HANZI,
                                        List.of("学"),
                                        List.of("学", "习"),
                                        null))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("audioAssetId");
    }

    @Test
    void cardPolicyRulesEnforceDec0902AndDec0911AndCompatibilityContract() {
        CardPolicyDomainRules.validateReviewPolicy(
                "FSRS-6", "ts-fsrs@5.4.2", new BigDecimal("0.90"), "v1", "{\"fuzz\":false}");
        assertThatThrownBy(
                        () ->
                                CardPolicyDomainRules.validateReviewPolicy(
                                        "FSRS-7",
                                        "ts-fsrs@6.0.1",
                                        new BigDecimal("0.90"),
                                        "v1",
                                        "{}"))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> CardPolicyDomainRules.validateDirection("MEANING_TO_HANZI"))
                .isInstanceOf(LearningValidationException.class);

        UUID cardId = UUID.randomUUID();
        CardPolicyDomainRules.validateCompatibilityDecision(
                cardId, 1, cardId, 1, 1, 2, CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE, "rev-1");
        CardPolicyDomainRules.validateCompatibilityDecision(
                cardId, 1, cardId, 2, 1, 2, CompatibilityOutcome.INCOMPATIBLE_NEW_VERSION, "rev-2");
        assertThatThrownBy(
                        () ->
                                CardPolicyDomainRules.validateCompatibilityDecision(
                                        cardId,
                                        1,
                                        cardId,
                                        2,
                                        1,
                                        2,
                                        CompatibilityOutcome.COMPATIBLE_EDITORIAL_REUSE,
                                        "rev-bad"))
                .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void characterOccurrenceRulesPreserveRepeatedAndSupplementaryHan() {
        // Repeated Han + supplementary CJK Extension B character U+20000 (𠀀).
        String word = "爸爸\uD840\uDC00";
        var positions = CharacterStrokeDomainRules.extractHanPositions(word);
        assertThat(positions).hasSize(3);
        assertThat(positions.get(0).codepointPosition()).isEqualTo(0);
        assertThat(positions.get(0).character()).isEqualTo("爸");
        assertThat(positions.get(1).codepointPosition()).isEqualTo(1);
        assertThat(positions.get(1).character()).isEqualTo("爸");
        assertThat(positions.get(2).codepointPosition()).isEqualTo(2);
        assertThat(positions.get(2).character()).isEqualTo("\uD840\uDC00");

        assertThat(
                        CharacterStrokeDomainRules.evaluateStrokeEligibility(
                                true, true, 8, 8, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
        assertThat(
                        CharacterStrokeDomainRules.evaluateStrokeEligibility(
                                false, false, null, 8, null, null, null))
                .isEqualTo(StrokeEligibilityStatus.BLOCKED_MISSING_STROKE);
        assertThat(
                        CharacterStrokeDomainRules.evaluateStrokeEligibility(
                                true, true, 7, 8, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(StrokeEligibilityStatus.BLOCKED_COUNT_MISMATCH);
    }

    @Test
    void audioLinkageRulesRejectMissingCorruptRevokedAndUnapprovedWithoutFallback() {
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                true, true, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(AudioEligibilityStatus.ELIGIBLE);
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                false, true, null, null, null))
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_MISSING);
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                true, false, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_CORRUPT);
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                true, true, "READY", "APPROVED", "RESTRICTED"))
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_REVOKED);
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                true, true, "READY", "APPROVED", "PENDING"))
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_RIGHTS_PENDING);
    }
}
