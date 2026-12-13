package com.laoban.learning.infrastructure.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.learning.domain.LearningValidationException;

import org.junit.jupiter.api.Test;

class D1ReadingProfileTest {
    @Test
    void finalProfileAcceptsSixReferenceReadings() {
        assertReading("哪儿", "nǎr", 1, true);
        assertReading("女儿", "nǚ'ér", 2, false);
        assertReading("一会儿", "yīhuìr", 2, true);
        assertReading("好玩儿", "hǎo wánr", 2, true);
        assertReading("好", "hǎo", 1, false);
        assertReading("儿", "ér", 1, false);
    }

    @Test
    void finalProfileRejectsSevenReferenceNegatives() {
        for (String[] pair :
                new String[][] {
                    {"好", "hǎor"},
                    {"哪儿", "nǎ"},
                    {"哪儿", "nǎ r"},
                    {"儿", "err"},
                    {"哪儿", "nǎrr"},
                    {"你好", "nǐ"},
                    {"A儿", "nǎr"}
                })
            assertThatThrownBy(() -> D1ReadingProfile.contextual(pair[0], pair[1]))
                    .as(pair[0] + " " + pair[1])
                    .isInstanceOf(LearningValidationException.class);
    }

    @Test
    void pinnedToneSegmentationAndInventory() {
        assertThat(D1ReadingProfile.normalize("nǐhǎo"))
                .containsExactly(
                        new D1ReadingProfile.Syllable("ni", 3, false),
                        new D1ReadingProfile.Syllable("hao", 3, false));
        assertThat(D1ReadingProfile.normalize("lǜ"))
                .containsExactly(new D1ReadingProfile.Syllable("lü", 4, false));
        assertThat(D1ReadingProfile.normalize("xi'an"))
                .containsExactly(
                        new D1ReadingProfile.Syllable("xi", 0, false),
                        new D1ReadingProfile.Syllable("an", 0, false));
        assertThatThrownBy(() -> D1ReadingProfile.normalize("xían"))
                .isInstanceOf(LearningValidationException.class);
    }

    private static void assertReading(String hanzi, String pinyin, int count, boolean erhua) {
        var actual = D1ReadingProfile.contextual(hanzi, pinyin);
        assertThat(actual).hasSize(count);
        assertThat(actual.getLast().erhua()).isEqualTo(erhua);
    }
}
