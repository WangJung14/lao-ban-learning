package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.laoban.catalog.domain.CatalogSearch;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class RankingPageWindowTest {
    @Test
    void slicesAllFivePagesWithoutChangingExactTotalOrOrder() {
        var items = new ArrayList<JdbcRankedSearch.Hit>();
        for (int i = 0; i < 100; i++) {
            items.add(new JdbcRankedSearch.Hit(null, null, null));
        }
        var window = new JdbcRankedSearch.RankedPage(items, 49999);
        for (int page = 1900; page < 1905; page++) {
            var query = new CatalogSearch("common", null, null, page, 20);
            var slice = JdbcRankedSearch.windowSlice(query, window);
            assertThat(slice.total()).isEqualTo(49999);
            assertThat(slice.items()).hasSize(20);
            for (int i = 0; i < 20; i++) {
                assertThat(slice.items().get(i)).isSameAs(items.get((page % 5) * 20 + i));
            }
        }
    }

    @Test
    void partialAndOutOfRangePagesRetainExactTotal() {
        var items = new ArrayList<JdbcRankedSearch.Hit>();
        for (int i = 0; i < 21; i++) {
            items.add(new JdbcRankedSearch.Hit(null, null, null));
        }
        var window = new JdbcRankedSearch.RankedPage(items, 121);
        var partial =
                JdbcRankedSearch.windowSlice(
                        new CatalogSearch("common", null, null, 6, 20), window);
        assertThat(partial.items()).hasSize(1);
        assertThat(partial.items().getFirst()).isSameAs(items.getLast());
        assertThat(partial.total()).isEqualTo(121);
        var outOfRange =
                JdbcRankedSearch.windowSlice(
                        new CatalogSearch("common", null, null, 7, 20), window);
        assertThat(outOfRange.items()).isEmpty();
        assertThat(outOfRange.total()).isEqualTo(121);
        var empty =
                JdbcRankedSearch.windowSlice(
                        new CatalogSearch("common", null, null, 10000, 20),
                        new JdbcRankedSearch.RankedPage(List.of(), 121));
        assertThat(empty.items()).isEmpty();
        assertThat(empty.total()).isEqualTo(121);
    }
}
