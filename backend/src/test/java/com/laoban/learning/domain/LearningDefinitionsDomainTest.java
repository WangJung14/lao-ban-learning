package com.laoban.learning.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;
import com.laoban.learning.domain.CardPolicyDomainRules.Fsrs6PolicyDocument;
import com.laoban.learning.domain.CharacterStrokeDomainRules.HanPosition;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;
import com.laoban.learning.domain.PinyinNormalizer.NotationMode;
import com.laoban.learning.domain.QuizRubricDomainRules.DistractorPolicy;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;
import com.laoban.learning.domain.QuizRubricDomainRules.StimulusContract;
import com.laoban.learning.domain.QuizRubricDomainRules.StimulusPromptKind;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

class LearningDefinitionsDomainTest {
    private static final List<BigDecimal> FSRS6_REF_21_WEIGHTS =
            List.of(
                    new BigDecimal("0.212"),
                    new BigDecimal("1.2931"),
                    new BigDecimal("2.3065"),
                    new BigDecimal("8.2956"),
                    new BigDecimal("6.4133"),
                    new BigDecimal("0.8334"),
                    new BigDecimal("3.0194"),
                    new BigDecimal("0.001"),
                    new BigDecimal("1.8722"),
                    new BigDecimal("0.1666"),
                    new BigDecimal("0.796"),
                    new BigDecimal("1.4835"),
                    new BigDecimal("0.0614"),
                    new BigDecimal("0.2629"),
                    new BigDecimal("1.6483"),
                    new BigDecimal("0.6014"),
                    new BigDecimal("1.8729"),
                    new BigDecimal("0.5425"),
                    new BigDecimal("0.0912"),
                    new BigDecimal("0.0658"),
                    new BigDecimal("0.1542"));

    private static Fsrs6PolicyDocument validFsrs6Document() {
        return new Fsrs6PolicyDocument(
                "FSRS-6",
                "ts-fsrs@5.4.2-ref-21",
                FSRS6_REF_21_WEIGHTS,
                false,
                true,
                List.of(1, 10),
                List.of(10),
                36500,
                "UTC_CALENDAR_DAY");
    }

    @Test
    void pinyinNormalizerMatches09G01GoldenVectorsAndRejectsArbitrarySyllables() {
        // PN001..PN008: tones 1-4 + neutral
        assertThat(PinyinNormalizer.canonicalKey("mā", NotationMode.MARKED)).isEqualTo("ma:1");
        assertThat(PinyinNormalizer.canonicalKey("má", NotationMode.MARKED)).isEqualTo("ma:2");
        assertThat(PinyinNormalizer.canonicalKey("mǎ", NotationMode.MARKED)).isEqualTo("ma:3");
        assertThat(PinyinNormalizer.canonicalKey("mà", NotationMode.MARKED)).isEqualTo("ma:4");
        assertThat(PinyinNormalizer.canonicalKey("ma", NotationMode.MARKED)).isEqualTo("ma:0");
        assertThat(PinyinNormalizer.canonicalKey("ma0", NotationMode.NUMBERED)).isEqualTo("ma:0");
        assertThat(PinyinNormalizer.canonicalKey("ma5", NotationMode.NUMBERED)).isEqualTo("ma:0");
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("ma", NotationMode.NUMBERED))
                .isInstanceOf(LearningValidationException.class);

        // PN009..PN022: ü preservation, n/l aliases, standard j/q/x/y orthography
        assertThat(PinyinNormalizer.canonicalKey("lǜ", NotationMode.MARKED)).isEqualTo("lü:4");
        assertThat(PinyinNormalizer.canonicalKey("lù", NotationMode.MARKED)).isEqualTo("lu:4");
        assertThat(PinyinNormalizer.canonicalKey("lv4", NotationMode.NUMBERED)).isEqualTo("lü:4");
        assertThat(PinyinNormalizer.canonicalKey("lu:4", NotationMode.NUMBERED)).isEqualTo("lü:4");
        assertThat(PinyinNormalizer.canonicalKey("nv3", NotationMode.NUMBERED)).isEqualTo("nü:3");
        assertThat(PinyinNormalizer.canonicalKey("ju4", NotationMode.NUMBERED)).isEqualTo("ju:4");
        assertThat(PinyinNormalizer.canonicalKey("qù", NotationMode.MARKED)).isEqualTo("qu:4");
        assertThat(PinyinNormalizer.canonicalKey("xue2", NotationMode.NUMBERED)).isEqualTo("xue:2");
        assertThat(PinyinNormalizer.canonicalKey("yǔ", NotationMode.MARKED)).isEqualTo("yu:3");
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("jv4", NotationMode.NUMBERED))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("jǜ", NotationMode.MARKED))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("yü3", NotationMode.NUMBERED))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("lv", NotationMode.MARKED))
                .isInstanceOf(LearningValidationException.class);

        // PN023..PN028: tone-mark carrier rules
        assertThat(PinyinNormalizer.canonicalKey("shuǐ", NotationMode.MARKED)).isEqualTo("shui:3");
        assertThat(PinyinNormalizer.canonicalKey("liǔ", NotationMode.MARKED)).isEqualTo("liu:3");
        assertThat(PinyinNormalizer.canonicalKey("guó", NotationMode.MARKED)).isEqualTo("guo:2");
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("shǔi", NotationMode.MARKED))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("lǐu", NotationMode.MARKED))
                .isInstanceOf(LearningValidationException.class);
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("gúo", NotationMode.MARKED))
                .isInstanceOf(LearningValidationException.class);

        // PN029..PN040: NFD, case, spacing, segmentation, apostrophe, joined a-initial rejection
        assertThat(PinyinNormalizer.canonicalKey("lu\u0308\u0300", NotationMode.MARKED))
                .isEqualTo("lü:4");
        assertThat(PinyinNormalizer.canonicalKey("ma\u030C", NotationMode.MARKED))
                .isEqualTo("ma:3");
        assertThat(PinyinNormalizer.canonicalKey("MǍ", NotationMode.MARKED)).isEqualTo("ma:3");
        assertThat(PinyinNormalizer.canonicalKey("  nǐ   hǎo  ", NotationMode.MARKED))
                .isEqualTo("ni:3 hao:3");
        assertThat(PinyinNormalizer.canonicalKey("ni3hao3", NotationMode.NUMBERED))
                .isEqualTo("ni:3 hao:3");
        assertThat(PinyinNormalizer.canonicalKey("nǐhǎo", NotationMode.MARKED))
                .isEqualTo("ni:3 hao:3");
        assertThat(PinyinNormalizer.canonicalKey("xièxie", NotationMode.MARKED))
                .isEqualTo("xie:4 xie:0");
        assertThat(PinyinNormalizer.canonicalKey("xī'ān", NotationMode.MARKED))
                .isEqualTo("xi:1 an:1");
        assertThat(PinyinNormalizer.canonicalKey("xī\u2019ān", NotationMode.MARKED))
                .isEqualTo("xi:1 an:1");
        assertThat(PinyinNormalizer.canonicalKey("xiān", NotationMode.MARKED)).isEqualTo("xian:1");
        assertThat(PinyinNormalizer.canonicalKey("xi1an1", NotationMode.NUMBERED))
                .isEqualTo("xi:1 an:1");
        assertThatThrownBy(() -> PinyinNormalizer.canonicalKey("xīān", NotationMode.MARKED))
                .isInstanceOf(LearningValidationException.class);

        // PN041..PN065: invalid forms, safety, arbitrary non-pinyin syllables, unsupported forms
        assertThat(PinyinNormalizer.canonicalKey("xiong1", NotationMode.NUMBERED))
                .isEqualTo("xiong:1");
        for (String invalidNumbered :
                List.of("ni3hao", "nǐ3", "ma33", "ma6", "ma３", "xyz1", "bong1", "  ")) {
            assertThatThrownBy(
                            () -> PinyinNormalizer.canonicalKey(invalidNumbered, NotationMode.NUMBERED))
                    .as("Reject invalid numbered input: %s", invalidNumbered)
                    .isInstanceOf(LearningValidationException.class);
        }
        for (String invalidMarked :
                List.of(
                        "ni3",
                        "mā\u0301",
                        "mạ",
                        "ｍǎ",
                        "m\u200Ba",
                        "m\u0430",
                        "ni\thao",
                        "ni--hao",
                        "'nǐ",
                        "xī''ān",
                        "",
                        "a".repeat(129),
                        "mā ".repeat(33).trim(),
                        "\uD800")) {
            assertThatThrownBy(
                            () -> PinyinNormalizer.canonicalKey(invalidMarked, NotationMode.MARKED))
                    .as("Reject invalid marked input: %s", invalidMarked)
                    .isInstanceOf(LearningValidationException.class);
        }
        for (String unsupported : List.of("huār", "ê", "m\u0300")) {
            assertThatThrownBy(
                            () -> PinyinNormalizer.canonicalKey(unsupported, NotationMode.MARKED))
                    .isInstanceOf(LearningValidationException.class)
                    .hasMessageContaining("unsupported");
        }
    }

    @Test
    void quizRubricAndTemplateValidationRejectsWrongTargetAnswerCollisionsAndLeaks() {
        // Valid HANZI_TO_PINYIN with explicit MARKED mode + LEXICAL role
        QuizRubricDomainRules.validateRubricPayload(
                QuestionKind.HANZI_TO_PINYIN,
                "爸爸",
                "bố",
                "ba:4 ba:0",
                NotationMode.MARKED,
                ReadingRole.LEXICAL,
                List.of("bà ba"),
                List.of("bà ba", "mā ma", "gē ge", "dì di"),
                null);

        // Reject wrong-target answer
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateRubricPayload(
                                        QuestionKind.HANZI_TO_MEANING,
                                        "爸爸",
                                        "bố",
                                        "ba:4 ba:0",
                                        null,
                                        null,
                                        List.of("mẹ"),
                                        List.of("mẹ", "anh", "chị"),
                                        null))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("senseGlossVi");

        // Reject normalized option collision
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateRubricPayload(
                                        QuestionKind.HANZI_TO_PINYIN,
                                        "爸爸",
                                        "bố",
                                        "ba:4 ba:0",
                                        NotationMode.MARKED,
                                        ReadingRole.LEXICAL,
                                        List.of("bà ba"),
                                        List.of("bà ba", "bàba", "mā ma"),
                                        null))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("collision");

        // Reject executable/HTML payload in typed StimulusContract
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateTemplateContracts(
                                        QuestionKind.HANZI_TO_MEANING,
                                        "爸爸",
                                        "ba:4 ba:0",
                                        new StimulusContract(
                                                StimulusPromptKind.HANZI_TEXT,
                                                "爸爸 <script>alert(1)</script>",
                                                "",
                                                null,
                                                "review/09K/01"),
                                        new DistractorPolicy(
                                                QuizRubricDomainRules.CLOSED_REVIEWED_BUNDLE_MODE,
                                                2,
                                                4,
                                                true,
                                                "review/09K/compat-01")))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("HTML");

        // Reject AUDIO_TO_HANZI cue leaking target Hanzi
        assertThatThrownBy(
                        () ->
                                QuizRubricDomainRules.validateTemplateContracts(
                                        QuestionKind.AUDIO_TO_HANZI,
                                        "爸爸",
                                        "ba:4 ba:0",
                                        new StimulusContract(
                                                StimulusPromptKind.AUDIO_CLIP,
                                                "Play audio for 爸爸",
                                                "",
                                                ReadingRole.LEXICAL,
                                                "review/09K/02"),
                                        new DistractorPolicy(
                                                QuizRubricDomainRules.CLOSED_REVIEWED_BUNDLE_MODE,
                                                2,
                                                4,
                                                true,
                                                "review/09K/compat-02")))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("leak");
    }

    @Test
    void fsrs6TypedPolicyRejectsIncompleteWeightsAndEnforces21WeightsAndBounds() {
        Fsrs6PolicyDocument valid = validFsrs6Document();
        CardPolicyDomainRules.validateReviewPolicy(
                "FSRS-6", "ts-fsrs@5.4.2", new BigDecimal("0.90"), "09M.02-v2", valid);
        String json = CardPolicyDomainRules.toCanonicalPolicyJson(valid);
        assertThat(json).contains("\"modelVersion\":\"FSRS-6\"").contains("\"enableFuzz\":false");

        // Reject wrong weight count (e.g. 19 weights instead of FSRS-6 21 weights)
        Fsrs6PolicyDocument wrongCount =
                new Fsrs6PolicyDocument(
                        "FSRS-6",
                        "bad-19",
                        FSRS6_REF_21_WEIGHTS.subList(0, 19),
                        false,
                        true,
                        List.of(1, 10),
                        List.of(10),
                        36500,
                        "UTC_CALENDAR_DAY");
        assertThatThrownBy(
                        () ->
                                CardPolicyDomainRules.validateReviewPolicy(
                                        "FSRS-6",
                                        "ts-fsrs@5.4.2",
                                        new BigDecimal("0.90"),
                                        "09M.02-v2",
                                        wrongCount))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("21");

        // Reject non-positive w20 decay
        List<BigDecimal> zeroDecay = new ArrayList<>(FSRS6_REF_21_WEIGHTS);
        zeroDecay.set(20, BigDecimal.ZERO);
        Fsrs6PolicyDocument badDecay =
                new Fsrs6PolicyDocument(
                        "FSRS-6",
                        "bad-decay",
                        zeroDecay,
                        false,
                        true,
                        List.of(1, 10),
                        List.of(10),
                        36500,
                        "UTC_CALENDAR_DAY");
        assertThatThrownBy(() -> CardPolicyDomainRules.validatePolicyDocument(badDecay))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("w20");

        // Reject editorial reuse when sense gloss or reading changed
        assertThatThrownBy(
                        () ->
                                CardPolicyDomainRules.validateEditorialSemanticEquivalence(
                                        "bố", "cha ruột khác nghĩa", "ba:4 ba:0", "ba:4 ba:0"))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("senseGlossVi");
        assertThatThrownBy(
                        () ->
                                CardPolicyDomainRules.validateEditorialSemanticEquivalence(
                                        "bố", "bố", "ba:4 ba:0", "ba:4 ba:4"))
                .isInstanceOf(LearningValidationException.class)
                .hasMessageContaining("canonicalReading");

        // Reject invalid compatibility decision
        UUID cardId = UUID.randomUUID();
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
                                        "review/09M/01"))
                .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void characterOccurrencePreservesSupplementaryCodepointsAndStrokeAudioFailClosed() {
        String supplementary = "\uD840\uDC00";
        List<HanPosition> positions =
                CharacterStrokeDomainRules.extractHanPositions("爸" + supplementary + "爸");
        assertThat(positions)
                .containsExactly(
                        new HanPosition(0, "爸"),
                        new HanPosition(1, supplementary),
                        new HanPosition(2, "爸"));

        assertThat(
                        CharacterStrokeDomainRules.evaluateStrokeEligibility(
                                true, true, 8, 8, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(StrokeEligibilityStatus.ELIGIBLE);
        assertThat(
                        CharacterStrokeDomainRules.evaluateStrokeEligibility(
                                true, true, 7, 8, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(StrokeEligibilityStatus.BLOCKED_COUNT_MISMATCH);
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                true, false, "READY", "APPROVED", "CLEARED"))
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_CORRUPT);
        assertThat(
                        AudioLinkageDomainRules.evaluateAssetEligibility(
                                true, true, "READY", "APPROVED", "RESTRICTED"))
                .isEqualTo(AudioEligibilityStatus.UNAVAILABLE_REVOKED);
    }
}
