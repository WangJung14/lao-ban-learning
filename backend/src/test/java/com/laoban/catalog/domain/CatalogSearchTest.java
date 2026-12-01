package com.laoban.catalog.domain;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CatalogSearchTest {
    @Test void normalizesValidSearch() {
        var search = new CatalogSearch("  Xué xí  ", null, null, 0, 20);
        assertThat(search.keyword()).isEqualTo("Xué xí");
        assertThat(search.normalizedPinyin()).isEqualTo("xuexi");
    }
    @Test void rejectsInvalidSearchBeforePersistence() {
        assertThatThrownBy(() -> new CatalogSearch("\u0301", null, null, 0, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CatalogSearch("a", null, null, -1, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CatalogSearch("a", null, null, 0, 101)).isInstanceOf(IllegalArgumentException.class);
    }
}
