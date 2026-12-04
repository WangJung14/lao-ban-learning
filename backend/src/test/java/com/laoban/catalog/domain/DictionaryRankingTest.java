package com.laoban.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.List;

class DictionaryRankingTest {
    private static DictionaryRanking.Match match(String query, String pinyin) {
        return DictionaryRanking.match(query, "绿", "綠", List.of(pinyin), List.of("Xanh lá"));
    }

    @Test
    void preservesUmlautAndNumberedTone() {
        assertThat(match("lu:4", "lǜ").score()).isEqualTo(950);
        assertThat(match("lv", "lǜ").score()).isEqualTo(900);
        assertThat(match("lu", "lǜ").score()).isZero();
        assertThat(match("lu9", "lǜ").score()).isZero();
    }

    @Test
    void exactTraditionalAndVietnamese() {
        assertThat(match("綠", "lǜ").score()).isEqualTo(1000);
        assertThat(match("xanh la", "lǜ").score()).isEqualTo(850);
        assertThat(match("%", "lǜ").score()).isZero();
    }

    @Test
    void numberedMultiSyllableAndPrefixFallback() {
        assertThat(
                        DictionaryRanking.match(
                                        "xue2xi2",
                                        "学习",
                                        "學習",
                                        List.of("xué xí"),
                                        List.of("Học tập"))
                                .score())
                .isEqualTo(950);
        assertThat(
                        DictionaryRanking.match(
                                        "xuexi",
                                        "学校",
                                        null,
                                        List.of("xuéxiào"),
                                        List.of("Trường học"))
                                .score())
                .isEqualTo(700);
    }

    @Test
    void numberedErhuaAndNeutralTonePreserveSyllableIdentity() {
        assertThat(match("na3r", "nǎr").type()).isEqualTo("PINYIN_TONE_EXACT");
        assertThat(match("mian4tiao2r", "miàn tiáor").score()).isEqualTo(950);
        assertThat(match("mian4tiao2r", "miàntiáor").score()).isEqualTo(950);
        assertThat(match("na3ren2", "nǎ rén").score()).isEqualTo(950);
        assertThat(match("na3r men2", "nǎr mén").score()).isEqualTo(950);
        assertThat(match("ma0", "ma").score()).isEqualTo(950);
        assertThat(match("ma5", "ma").score()).isEqualTo(950);
        assertThat(match("na9r", "nǎr").score()).isZero();
        assertThat(match("na3rr", "nǎr").score()).isZero();
    }

    @Test
    void tonePrefixRequiresCompleteSyllables() {
        assertThat(match("xi1", "xīng").type()).isEqualTo("PINYIN_PLAIN_PREFIX");
        assertThat(match("xi1", "xī guā").type()).isEqualTo("PINYIN_TONE_PREFIX");
        assertThat(match("xi1", "xīguā").type()).isEqualTo("PINYIN_TONE_PREFIX");
        assertThat(match("xue2xi2", "xuéxí").type()).isEqualTo("PINYIN_TONE_EXACT");
        assertThat(match("xi1", "xí").type()).isEqualTo("PINYIN_PLAIN_EXACT");
        assertThat(match("xue2xi2", "xuéxiào").type()).isEqualTo("PINYIN_PLAIN_PREFIX");
    }
}
