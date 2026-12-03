package com.laoban.catalog.application;
import com.laoban.catalog.domain.SearchNormalizer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SearchNormalizerTest {
    @Test void normalizesVietnameseAndPinyin() {
        assertEquals("hoc tap", SearchNormalizer.normalize(" HỌC TẬP "));
        assertEquals("do", SearchNormalizer.normalize("ĐỎ"));
        assertEquals("xuexi", SearchNormalizer.pinyin("Xué xí"));
        assertEquals("学习", SearchNormalizer.normalize("学习"));
    }
    @Test void preservesLiteralSearchCharacters() {
        assertEquals("%_'", SearchNormalizer.normalize("%_'"));
        assertEquals("", SearchNormalizer.normalize("\u0301"));
    }
}
