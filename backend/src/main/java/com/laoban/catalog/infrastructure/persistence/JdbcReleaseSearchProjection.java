package com.laoban.catalog.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.domain.DictionaryRanking;
import com.laoban.catalog.domain.DictionaryRanking.SearchKey;
import com.laoban.release.application.port.out.ReleaseSearchProjection;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcReleaseSearchProjection implements ReleaseSearchProjection {
    public static final int NORMALIZER_VERSION = 2;
    private static final int BATCH_SIZE = 500;
    private static final UUID DEMO = UUID.fromString("00000000-0000-4000-8000-000000000050");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcReleaseSearchProjection(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private record Source(String type, UUID id, int revision, List<SearchKey> keys) {}

    private record IndexedKey(Source source, int ordinal, SearchKey key) {}

    private record Seal(String digest, long words, long characters) {}

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void build(UUID releaseId) {
        buildProjection(releaseId);
    }

    /** Also used by Flyway with its transaction-bound connection, never a separate transaction. */
    public void buildProjection(UUID releaseId) {
        jdbc.queryForObject(
                "SELECT id FROM catalog_releases WHERE id=? FOR UPDATE", UUID.class, releaseId);
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM dictionary_search_projections WHERE"
                                + " release_id=? AND normalizer_version=?)",
                        Boolean.class,
                        releaseId,
                        NORMALIZER_VERSION))) {
            return;
        }
        Seal seal = seal(releaseId);
        long words = 0;
        long characters = 0;
        long keys = 0;
        for (String type : List.of("WORD", "CHARACTER")) {
            UUID after = null;
            while (true) {
                List<Source> batch = sources(releaseId, type, after);
                if (batch.isEmpty()) {
                    break;
                }
                List<IndexedKey> indexed = new ArrayList<>();
                for (Source source : batch) {
                    for (int i = 0; i < source.keys().size(); i++) {
                        indexed.add(new IndexedKey(source, i, source.keys().get(i)));
                    }
                }
                insert(releaseId, indexed);
                keys += indexed.size();
                if (type.equals("WORD")) {
                    words += batch.size();
                } else {
                    characters += batch.size();
                }
                after = batch.getLast().id();
            }
        }
        if (words != seal.words() || characters != seal.characters()) {
            throw new IllegalStateException("Search projection does not match snapshot counts");
        }
        jdbc.update(
                """
INSERT INTO dictionary_search_projections(release_id,normalizer_version,content_digest,word_count,character_count,key_count)
VALUES (?,?,?,?,?,?)
""",
                releaseId,
                NORMALIZER_VERSION,
                seal.digest(),
                words,
                characters,
                keys);
    }

    private Seal seal(UUID release) {
        return jdbc
                .query(
                        """
SELECT content_digest,word_count,character_count FROM catalog_release_seals
WHERE release_id=? AND kind='MANAGED'
UNION ALL
SELECT NULL,(SELECT count(*) FROM release_words w WHERE w.release_id=r.id),0::bigint
FROM catalog_releases r WHERE r.id=? AND r.id=? AND r.version='demo-1' AND r.status='PUBLISHED'
AND NOT EXISTS(SELECT 1 FROM catalog_release_seals s WHERE s.release_id=r.id)
""",
                        (row, i) ->
                                new Seal(
                                        row.getString("content_digest"),
                                        row.getLong("word_count"),
                                        row.getLong("character_count")),
                        release,
                        release,
                        DEMO)
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Search requires a sealed release"));
    }

    private List<Source> sources(UUID release, String type, UUID after) {
        boolean word = type.equals("WORD");
        String sql =
                word
                        ? """
SELECT w.word_id AS id,w.revision_no,w.hanzi,w.traditional,w.pinyin,w.meaning_vi,NULL::text AS readings
FROM release_words p JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
WHERE p.release_id=?
"""
                        : """
SELECT c.id,p.character_revision_no AS revision_no,c.hanzi,r.traditional,NULL::text AS pinyin,r.meaning_vi,r.readings::text
FROM release_character_revisions p JOIN characters c ON c.id=p.character_id
JOIN character_revisions r ON r.character_id=p.character_id AND r.revision_no=p.character_revision_no
WHERE p.release_id=?
""";
        String identity = word ? "p.word_id" : "p.character_id";
        List<Object> args = new ArrayList<>();
        args.add(release);
        if (after != null) {
            sql += " AND " + identity + ">?";
            args.add(after);
        }
        sql += " ORDER BY " + identity + " LIMIT ?";
        args.add(BATCH_SIZE);
        return jdbc.query(
                sql,
                (row, i) -> {
                    List<String> readings = new ArrayList<>();
                    List<String> meanings = new ArrayList<>();
                    meanings.add(row.getString("meaning_vi"));
                    if (word) {
                        readings.add(row.getString("pinyin"));
                    } else {
                        readCharacter(row.getString("readings"), readings, meanings);
                    }
                    return new Source(
                            type,
                            row.getObject("id", UUID.class),
                            row.getInt("revision_no"),
                            DictionaryRanking.indexKeys(
                                    row.getString("hanzi"),
                                    row.getString("traditional"),
                                    readings,
                                    meanings));
                },
                args.toArray());
    }

    private void readCharacter(String raw, List<String> readings, List<String> meanings) {
        try {
            var values = json.readTree(raw);
            if (!values.isArray()) {
                throw new IllegalStateException("Invalid character readings in snapshot");
            }
            for (var value : values) {
                if (!value.path("pinyin").isTextual()) {
                    throw new IllegalStateException("Missing character Pinyin");
                }
                readings.add(value.get("pinyin").asText());
                if (value.path("meaningVi").isTextual()) {
                    meanings.add(value.get("meaningVi").asText());
                }
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Invalid character readings in snapshot", e);
        }
    }

    private void insert(UUID release, List<IndexedKey> keys) {
        jdbc.batchUpdate(
                """
INSERT INTO dictionary_search_keys(release_id,normalizer_version,entity_type,entity_id,revision_no,key_no,channel,key_value)
VALUES (?,?,?,?,?,?,?,?)
""",
                keys,
                BATCH_SIZE,
                (statement, value) -> {
                    statement.setObject(1, release);
                    statement.setInt(2, NORMALIZER_VERSION);
                    statement.setString(3, value.source().type());
                    statement.setObject(4, value.source().id());
                    statement.setInt(5, value.source().revision());
                    statement.setInt(6, value.ordinal());
                    statement.setString(7, value.key().channel());
                    statement.setString(8, value.key().value());
                });
    }
}
