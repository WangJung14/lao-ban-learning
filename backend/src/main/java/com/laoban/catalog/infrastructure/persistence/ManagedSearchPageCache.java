package com.laoban.catalog.infrastructure.persistence;

import com.laoban.catalog.domain.CatalogSearch;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Bounded immutable result pages, never cached authorization or media. */
final class ManagedSearchPageCache {
    static final int MAX_PAGES = 64;
    static final int MAX_TEXT_CHARS = 65536;

    record Key(CatalogSearch query, String type, String digest, String levelName, String version) {}

    private final Map<Key, JdbcRankedSearch.RankedPage> pages =
            new LinkedHashMap<>(16, 0.75f, true);

    synchronized JdbcRankedSearch.RankedPage get(Key key) {
        return pages.get(key);
    }

    /** Scheduling hint only: never authorizes or returns cached content. */
    synchronized boolean hasGlobalCandidate(CatalogSearch q, String type) {
        if (q.releaseId() != null || q.topicId() != null) return false;
        return pages.keySet().stream()
                .anyMatch(
                        key ->
                                key.type().equals(type)
                                        && key.query().keyword().equals(q.keyword())
                                        && Objects.equals(key.query().levelId(), q.levelId())
                                        && key.query().topicId() == null
                                        && key.query().page() == q.page()
                                        && key.query().size() == q.size());
    }

    void put(Key key, JdbcRankedSearch.RankedPage page) {
        // Bound entry count and retained text, including character reading glosses.
        // This is not an exact JVM RSS budget. No database work under the cache lock.
        if (page.items().size() > 100 || textChars(page) > MAX_TEXT_CHARS) {
            metric("oversize");
            return;
        }
        synchronized (this) {
            pages.put(key, page);
            if (pages.size() > MAX_PAGES) {
                pages.remove(pages.keySet().iterator().next());
                metric("evicted");
            }
        }
    }

    private static void metric(String outcome) {
        io.micrometer.core.instrument.Metrics.counter(
                        "laoban.dictionary.sql.page_cache", "outcome", outcome)
                .increment();
    }

    private static long textChars(JdbcRankedSearch.RankedPage page) {
        long chars = 0;
        for (var hit : page.items()) {
            var item = hit.item();
            chars += length(item.hanzi()) + length(item.traditional()) + length(item.meaningVi());
            chars += length(item.releaseVersion()) + length(item.matchType()) + length(item.type());
            for (var pinyin : item.pinyin()) chars += length(pinyin);
            if (hit.word() != null) chars += length(hit.word().levelName());
            if (hit.character() != null) {
                chars += length(hit.character().radical());
                for (var reading : hit.character().readings()) {
                    chars += length(reading.pinyin()) + length(reading.meaningVi());
                }
            }
            if (chars > MAX_TEXT_CHARS) return chars;
        }
        return chars;
    }

    private static long length(String value) {
        return value == null ? 0 : value.length();
    }
}
