package com.laoban.catalog.application;

import java.text.Normalizer;
import java.util.Locale;

public final class SearchNormalizer {
    private SearchNormalizer() {}
    public static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT).replace('đ','d').strip();
    }
    public static String pinyin(String value) {
        return normalize(value).replaceAll("\\s+", "");
    }
}
