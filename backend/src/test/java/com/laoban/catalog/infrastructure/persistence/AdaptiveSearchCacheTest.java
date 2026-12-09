package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.domain.CatalogSearch;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class AdaptiveSearchCacheTest {
    private static ManagedSearchPageCache.Key key(String keyword) {
        return new ManagedSearchPageCache.Key(
                new CatalogSearch(keyword, null, null, 0, 100), "ALL", "digest", "HSK", "v1");
    }

    private static JdbcRankedSearch.RankedPage positive() {
        var item =
                new SearchItem(
                        "WORD",
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "v1",
                        1,
                        UUID.randomUUID(),
                        "一",
                        null,
                        List.of("yī"),
                        "one",
                        "HANZI");
        return new JdbcRankedSearch.RankedPage(
                List.of(new JdbcRankedSearch.Hit(item, null, null)), 1);
    }

    @Test
    void emptyPagesNeverDisplacePositiveEntries() {
        var cache = new ManagedSearchPageCache(true);
        var target = key("target");
        var value = positive();
        cache.put(target, value);
        for (int i = 0; i < 80; i++) {
            cache.put(key("empty-" + i), new JdbcRankedSearch.RankedPage(List.of(), 0));
        }
        assertThat(cache.get(target)).isSameAs(value);
        assertThat(cache.size()).isEqualTo(9);
        assertThat(cache.get(key("empty-0"))).isNull();
        assertThat(cache.get(key("empty-79"))).isNotNull();
    }

    @Test
    void positivesCanUseFullBudgetAndEvictOldPositiveEntries() {
        var cache = new ManagedSearchPageCache(true);
        var target = key("target");
        cache.put(target, positive());
        for (int i = 0; i < 63; i++) cache.put(key("positive-" + i), positive());
        assertThat(cache.size()).isEqualTo(64);
        cache.put(key("empty"), new JdbcRankedSearch.RankedPage(List.of(), 5));
        assertThat(cache.get(key("empty"))).isNull();
        assertThat(cache.get(target)).isNotNull();
        // Refresh target; next positive insert evicts the oldest other positive.
        cache.put(key("next"), positive());
        assertThat(cache.get(key("positive-0"))).isNull();
        assertThat(cache.size()).isEqualTo(64);
        assertThat(cache.get(target)).isNotNull();
    }

    @Test
    void defaultPolicyRemainsLru() {
        var cache = new ManagedSearchPageCache();
        var target = key("target");
        cache.put(target, positive());
        for (int i = 0; i < 80; i++) {
            cache.put(key("empty-" + i), new JdbcRankedSearch.RankedPage(List.of(), 0));
        }
        assertThat(cache.get(target)).isNull();
        assertThat(cache.size()).isEqualTo(64);
    }
}
