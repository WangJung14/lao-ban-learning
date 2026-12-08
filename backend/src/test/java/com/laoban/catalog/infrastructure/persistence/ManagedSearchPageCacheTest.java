package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.laoban.catalog.application.model.CatalogDtos.SearchItem;
import com.laoban.catalog.domain.CatalogSearch;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class ManagedSearchPageCacheTest {
    private static final UUID RELEASE = UUID.randomUUID();

    private static ManagedSearchPageCache.Key key(int page) {
        return new ManagedSearchPageCache.Key(
                new CatalogSearch("common", null, null, page, 20, RELEASE),
                "ALL",
                "a".repeat(64),
                "fixture",
                "v1");
    }

    @Test
    void retainsExactEmptyTotalsAndEvictsLeastRecentlyUsedPage() {
        var cache = new ManagedSearchPageCache();
        for (int i = 0; i < ManagedSearchPageCache.MAX_PAGES; i++) {
            cache.put(key(i), new JdbcRankedSearch.RankedPage(List.of(), i));
        }
        assertThat(cache.get(key(0)).total()).isZero();
        cache.put(key(64), new JdbcRankedSearch.RankedPage(List.of(), 64));
        assertThat(cache.get(key(1))).isNull();
        assertThat(cache.get(key(0))).isNotNull();
        assertThat(cache.get(key(64)).total()).isEqualTo(64);
    }

    @Test
    void globalSchedulingHintMatchesQueryShapeWithoutAuthorizingOrRefreshingLru() {
        var cache = new ManagedSearchPageCache();
        var global = new CatalogSearch("common", null, null, 0, 20);
        assertThat(cache.hasGlobalCandidate(global, "ALL")).isFalse();
        for (int i = 0; i < ManagedSearchPageCache.MAX_PAGES; i++) {
            cache.put(key(i), new JdbcRankedSearch.RankedPage(List.of(), i));
        }
        assertThat(cache.hasGlobalCandidate(global, "ALL")).isTrue();
        assertThat(cache.hasGlobalCandidate(global, "WORD")).isFalse();
        assertThat(cache.hasGlobalCandidate(key(0).query(), "ALL")).isFalse();
        assertThat(
                        cache.hasGlobalCandidate(
                                new CatalogSearch("common", UUID.randomUUID(), null, 0, 20), "ALL"))
                .isFalse();
        assertThat(
                        cache.hasGlobalCandidate(
                                new CatalogSearch("common", null, UUID.randomUUID(), 0, 20), "ALL"))
                .isFalse();
        cache.put(key(64), new JdbcRankedSearch.RankedPage(List.of(), 64));
        assertThat(cache.hasGlobalCandidate(global, "ALL")).isFalse();
    }

    @Test
    void refusesOversizedTextWithoutEvictingExistingPage() {
        var cache = new ManagedSearchPageCache();
        cache.put(key(0), new JdbcRankedSearch.RankedPage(List.of(), 0));
        var item =
                new SearchItem(
                        "WORD",
                        UUID.randomUUID(),
                        RELEASE,
                        "v1",
                        1,
                        UUID.randomUUID(),
                        "书",
                        null,
                        List.of("shu1"),
                        "a".repeat(ManagedSearchPageCache.MAX_TEXT_CHARS + 1),
                        "VI_CONTAINS");
        cache.put(
                key(1),
                new JdbcRankedSearch.RankedPage(
                        List.of(new JdbcRankedSearch.Hit(item, null, null)), 1));
        assertThat(cache.get(key(1))).isNull();
        assertThat(cache.get(key(0))).isNotNull();
    }
}
