package com.laoban.catalog.infrastructure.persistence;

import com.laoban.catalog.domain.CatalogSearch;

import java.util.LinkedHashMap;
import java.util.Map;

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

    void put(Key key, JdbcRankedSearch.RankedPage page) {
        // Bound entry count and retained text, including character reading glosses.
        // This is not an exact JVM RSS budget. No database work under the cache lock.
        if (page.items().size() > 100 || textChars(page) > MAX_TEXT_CHARS) return;
        synchronized (this) {
            pages.put(key, page);
            if (pages.size() > MAX_PAGES) pages.remove(pages.keySet().iterator().next());
        }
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
