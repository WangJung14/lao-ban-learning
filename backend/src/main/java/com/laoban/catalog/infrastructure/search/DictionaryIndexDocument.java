package com.laoban.catalog.infrastructure.search;

import com.laoban.catalog.domain.DictionaryRanking.SearchKey;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Pure wire mapper for sealed projection keys. No network, Spring bean or authorization. */
public final class DictionaryIndexDocument {
    public static final int SCHEMA_VERSION = 1;
    public static final int RANK_VERSION = 1;
    public static final int NORMALIZER_VERSION = 2;
    public static final List<String> CHANNELS =
            List.of("HANZI_SIMPLIFIED", "HANZI_TRADITIONAL", "PINYIN_PLAIN", "PINYIN_TONE", "VI");

    private DictionaryIndexDocument() {}

    public enum EntityType {
        WORD,
        CHARACTER
    }

    public record Document(String id, Map<String, Object> source) {
        public Document {
            source = Map.copyOf(source);
        }
    }

    /**
     * Accepts only already normalized keys from the committed V2 projection. Caller must validate
     * the release seal, exact membership and topic snapshot before invoking this mapper.
     */
    public static Document create(
            UUID release,
            String digest,
            UUID level,
            EntityType type,
            UUID entity,
            int revision,
            List<UUID> topics,
            List<SearchKey> keys) {
        Objects.requireNonNull(release);
        Objects.requireNonNull(level);
        Objects.requireNonNull(type);
        Objects.requireNonNull(entity);
        if (digest == null || !digest.matches("[0-9a-f]{64}") || revision < 1) {
            throw new IllegalArgumentException("Managed digest and positive revision required");
        }
        Map<String, LinkedHashSet<String>> grouped = new LinkedHashMap<>();
        CHANNELS.forEach(channel -> grouped.put(channel, new LinkedHashSet<>()));
        for (SearchKey key : keys) {
            if (key == null || !grouped.containsKey(key.channel())) {
                throw new IllegalArgumentException("Unknown search channel");
            }
            String value = key.value();
            // Lucene keyword terms have a hard byte limit. Reject rather than silently ignore.
            if (value == null
                    || value.isEmpty()
                    || value.getBytes(StandardCharsets.UTF_8).length > 32766
                    || value.codePoints().anyMatch(cp -> cp >= 0xD800 && cp <= 0xDFFF)) {
                throw new IllegalArgumentException("Invalid normalized search key");
            }
            grouped.get(key.channel()).add(value);
        }
        if (grouped.get("HANZI_SIMPLIFIED").size() != 1) {
            throw new IllegalArgumentException("Exactly one simplified Hanzi identity required");
        }
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("schema", SCHEMA_VERSION);
        source.put("rank_version", RANK_VERSION);
        source.put("normalizer", NORMALIZER_VERSION);
        source.put("release", release.toString());
        source.put("digest", digest);
        source.put("level", level.toString());
        source.put("type", type.name());
        source.put("entity", entity.toString());
        source.put("revision", revision);
        source.put("topic", topics.stream().map(UUID::toString).distinct().sorted().toList());
        for (String channel : CHANNELS) {
            List<String> values = new ArrayList<>(grouped.get(channel));
            values.sort(String::compareTo);
            List<String> immutable = List.copyOf(values);
            source.put(channel, immutable);
            source.put(channel + "_wc", immutable);
        }
        // Keep full identity, not a lossy hash; schema/rank/normalizer changes require reindex.
        String id =
                SCHEMA_VERSION
                        + ":"
                        + RANK_VERSION
                        + ":"
                        + NORMALIZER_VERSION
                        + ":"
                        + release
                        + ":"
                        + digest
                        + ":"
                        + type.name()
                        + ":"
                        + entity
                        + ":"
                        + revision;
        return new Document(id, source);
    }
}
