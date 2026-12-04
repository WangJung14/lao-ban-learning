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
}
