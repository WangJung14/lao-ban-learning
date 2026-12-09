package com.laoban.catalog.infrastructure.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.domain.DictionaryRanking.SearchKey;
import com.laoban.catalog.infrastructure.search.DictionaryIndexDocument.Document;
import com.laoban.catalog.infrastructure.search.DictionaryIndexDocument.EntityType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Each claim/completion is one committed SQL statement; no network inside a DB transaction. */
@Repository
public class DictionaryIndexOutbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public DictionaryIndexOutbox(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Claim(
            UUID release,
            String digest,
            UUID token,
            int attempts,
            UUID level,
            long words,
            long characters,
            long keys) {}

    public record Ready(UUID release, String digest, String index, long count, String checksum) {}

    public List<Ready> readyBatch(UUID after) {
        return jdbc.query(
                """
SELECT o.release_id,o.content_digest,o.index_name,o.document_count,o.manifest_sha256
FROM dictionary_index_outbox o JOIN visible_catalog_levels v ON v.release_id=o.release_id
WHERE o.state='READY' AND (?::uuid IS NULL OR o.release_id>?)
ORDER BY o.release_id LIMIT 10
""",
                (r, i) ->
                        new Ready(
                                r.getObject("release_id", UUID.class),
                                r.getString("content_digest"),
                                r.getString("index_name"),
                                r.getLong("document_count"),
                                r.getString("manifest_sha256")),
                after,
                after);
    }

    public boolean invalidate(Ready ready, String reason) {
        return jdbc.update(
                        """
UPDATE dictionary_index_outbox SET state='PENDING',attempts=0,available_at=clock_timestamp(),
 index_name=NULL,document_count=NULL,manifest_sha256=NULL,last_error=?
WHERE release_id=? AND content_digest=? AND state='READY' AND index_name=? AND manifest_sha256=?
""",
                        reason,
                        ready.release(),
                        ready.digest(),
                        ready.index(),
                        ready.checksum())
                == 1;
    }

    public record Cursor(String type, UUID entity) {}

    public record Row(Document document, Cursor cursor, int keyCount) {}

    public Optional<Claim> claim() {
        // A crash on the final attempt goes to DEAD instead of remaining RUNNING forever.
        jdbc.update(
                """
UPDATE dictionary_index_outbox SET state='DEAD',lease_token=NULL,lease_until=NULL,last_error='LEASE_EXPIRED'
WHERE state='RUNNING' AND lease_until<=clock_timestamp() AND attempts=5
""");
        return jdbc
                .query(
                        """
WITH candidate AS (
 SELECT o.release_id FROM dictionary_index_outbox o
 JOIN visible_catalog_levels v ON v.release_id=o.release_id
 WHERE o.attempts<5 AND ((o.state='PENDING' AND o.available_at<=clock_timestamp())
 OR (o.state='RUNNING' AND o.lease_until<=clock_timestamp()))
 ORDER BY o.available_at,o.release_id FOR UPDATE OF o SKIP LOCKED LIMIT 1
), claimed AS (
 UPDATE dictionary_index_outbox o SET state='RUNNING',attempts=attempts+1,
 lease_token=?,lease_until=clock_timestamp()+interval '15 minutes',last_error=NULL
 FROM candidate c WHERE o.release_id=c.release_id RETURNING o.*
)
SELECT c.*,r.level_id,p.word_count,p.character_count,p.key_count FROM claimed c
JOIN catalog_releases r ON r.id=c.release_id
JOIN dictionary_search_projections p ON p.release_id=c.release_id
 AND p.content_digest=c.content_digest AND p.normalizer_version=2
""",
                        (r, i) ->
                                new Claim(
                                        r.getObject("release_id", UUID.class),
                                        r.getString("content_digest"),
                                        r.getObject("lease_token", UUID.class),
                                        r.getInt("attempts"),
                                        r.getObject("level_id", UUID.class),
                                        r.getLong("word_count"),
                                        r.getLong("character_count"),
                                        r.getLong("key_count")),
                        UUID.randomUUID())
                .stream()
                .findFirst();
    }

    public boolean eligible(Claim c) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM dictionary_index_outbox o
 JOIN visible_catalog_levels v ON v.release_id=o.release_id
 WHERE o.release_id=? AND o.content_digest=? AND o.state='RUNNING'
 AND o.lease_token=? AND o.lease_until>clock_timestamp())
""",
                        Boolean.class,
                        c.release(),
                        c.digest(),
                        c.token()));
    }

    public boolean complete(Claim c, String index, long count, String checksum) {
        if (count != c.words() + c.characters())
            throw new IllegalArgumentException("Count mismatch");
        return jdbc.update(
                        """
UPDATE dictionary_index_outbox o SET state='READY',index_name=?,document_count=?,manifest_sha256=?,
 lease_token=NULL,lease_until=NULL,last_error=NULL
WHERE release_id=? AND content_digest=? AND state='RUNNING' AND lease_token=?
 AND lease_until>clock_timestamp()
 AND EXISTS(SELECT 1 FROM visible_catalog_levels v WHERE v.release_id=o.release_id)
""",
                        index,
                        count,
                        checksum,
                        c.release(),
                        c.digest(),
                        c.token())
                == 1;
    }

    public void fail(Claim c, String reason) {
        jdbc.update(
                """
UPDATE dictionary_index_outbox SET state=CASE WHEN attempts>=5 THEN 'DEAD' ELSE 'PENDING' END,
 available_at=clock_timestamp()+make_interval(secs=>30*attempts*attempts),
 lease_token=NULL,lease_until=NULL,last_error=?
WHERE release_id=? AND state='RUNNING' AND lease_token=? AND lease_until>clock_timestamp()
""",
                reason,
                c.release(),
                c.token());
    }

    /** Export from the sealed, finalized V2 projection, not live editable content. */
    public List<Row> page(Claim c, Cursor after) {
        return jdbc.query(
                """
WITH batch AS (
 SELECT k.entity_type,k.entity_id,k.revision_no,
 jsonb_agg(jsonb_build_array(k.channel,k.key_value) ORDER BY k.key_no) AS keys
 FROM dictionary_search_keys k
 WHERE k.release_id=? AND k.normalizer_version=2
 AND (k.entity_type,k.entity_id)>(?::varchar,?::uuid)
 GROUP BY k.entity_type,k.entity_id,k.revision_no
 ORDER BY k.entity_type,k.entity_id LIMIT 100
)
SELECT b.*,coalesce((
 SELECT jsonb_agg(DISTINCT t.topic_id) FROM release_word_topics t
 JOIN release_words w ON w.release_id=t.release_id AND w.word_id=t.word_id
 WHERE t.release_id=? AND ((b.entity_type='WORD' AND w.word_id=b.entity_id AND w.revision_no=b.revision_no)
 OR (b.entity_type='CHARACTER' AND EXISTS(SELECT 1 FROM word_character_links l
 WHERE l.word_id=w.word_id AND l.revision_no=w.revision_no AND l.character_id=b.entity_id
 AND l.character_revision_no=b.revision_no)))
),'[]'::jsonb) AS topics FROM batch b ORDER BY b.entity_type,b.entity_id
""",
                (r, i) -> {
                    try {
                        var keys = new java.util.ArrayList<SearchKey>();
                        for (var k : json.readTree(r.getString("keys")))
                            keys.add(new SearchKey(k.get(0).asText(), k.get(1).asText()));
                        var topics = new java.util.ArrayList<UUID>();
                        for (var t : json.readTree(r.getString("topics")))
                            topics.add(UUID.fromString(t.asText()));
                        String type = r.getString("entity_type");
                        UUID entity = r.getObject("entity_id", UUID.class);
                        return new Row(
                                DictionaryIndexDocument.create(
                                        c.release(),
                                        c.digest(),
                                        c.level(),
                                        EntityType.valueOf(type),
                                        entity,
                                        r.getInt("revision_no"),
                                        topics,
                                        keys),
                                new Cursor(type, entity),
                                keys.size());
                    } catch (java.io.IOException e) {
                        throw new IllegalStateException("Invalid sealed projection", e);
                    }
                },
                c.release(),
                after == null ? "" : after.type(),
                after == null ? new UUID(0, 0) : after.entity(),
                c.release());
    }
}
