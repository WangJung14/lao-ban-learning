package com.laoban.offline.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.offline.application.port.in.OfflinePackageService.*;
import com.laoban.offline.application.port.out.OfflinePackageRepository;
import com.laoban.offline.domain.OfflinePackageException;
import com.laoban.offline.domain.OfflinePackageException.Kind;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Repository
public class JdbcOfflinePackageRepository implements OfflinePackageRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcOfflinePackageRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public boolean activeUser(UUID actor) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM identity_users WHERE id=? AND status='ACTIVE' AND role IN ('USER','ADMIN'))
""",
                        Boolean.class,
                        actor));
    }

    @Override
    public RightsStatus rights(UUID asset) {
        return jdbc
                .query(
                        """
SELECT a.id,a.row_version,d.id AS decision_id,d.asset_row_version,d.allowed,
 coalesce(a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
     AND d.allowed AND d.asset_row_version=a.row_version,false) AS eligible
FROM media_assets a LEFT JOIN LATERAL (SELECT x.id,x.asset_row_version,x.allowed
 FROM offline_media_decisions x WHERE x.asset_id=a.id ORDER BY x.decision_sequence DESC LIMIT 1) d ON true
WHERE a.id=?
""",
                        (r, i) ->
                                new RightsStatus(
                                        r.getObject(1, UUID.class),
                                        r.getLong(2),
                                        r.getObject(3, UUID.class),
                                        r.getObject(4, Long.class),
                                        r.getBoolean(5),
                                        r.getBoolean(6)),
                        asset)
                .stream()
                .findFirst()
                .orElseThrow(() -> failure(Kind.NOT_FOUND, "Asset not found"));
    }

    @Override
    public Rights decide(
            UUID actor, UUID asset, long version, UUID expected, boolean allowed, String evidence) {
        var rows =
                jdbc.query(
                        """
SELECT row_version,status,review_status,rights_status FROM media_assets WHERE id=? FOR UPDATE
""",
                        (r, i) ->
                                new Object[] {
                                    r.getLong(1), r.getString(2), r.getString(3), r.getString(4)
                                },
                        asset);
        if (rows.isEmpty()) throw failure(Kind.NOT_FOUND, "Asset not found");
        Object[] a = rows.getFirst();
        var latest =
                jdbc
                        .query(
                                """
SELECT id FROM offline_media_decisions WHERE asset_id=? ORDER BY decision_sequence DESC LIMIT 1
""",
                                (r, i) -> r.getObject(1, UUID.class),
                                asset)
                        .stream()
                        .findFirst()
                        .orElse(null);
        if (!Objects.equals(a[0], version) || !Objects.equals(latest, expected))
            throw failure(Kind.CONFLICT, "Asset or offline decision changed");
        if (allowed && !("READY".equals(a[1]) && "APPROVED".equals(a[2]) && "CLEARED".equals(a[3])))
            throw failure(Kind.CONFLICT, "Asset is not eligible");
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO offline_media_decisions(id,asset_id,asset_row_version,allowed,evidence_reference,actor_id)
VALUES (?,?,?,?,?,?)
""",
                id,
                asset,
                version,
                allowed,
                evidence,
                actor);
        return new Rights(id, asset, version, allowed);
    }

    @Override
    public Optional<UUID> activeRelease(UUID level) {
        return jdbc
                .query(
                        "SELECT release_id FROM offline_release_eligible WHERE level_id=?",
                        (r, i) -> r.getObject(1, UUID.class),
                        level)
                .stream()
                .findFirst();
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Policy> policy(UUID release) {
        var found =
                jdbc
                        .query(
                                """
SELECT * FROM offline_release_eligible WHERE release_id=?
""",
                                (r, i) ->
                                        new Release(
                                                r.getObject("release_id", UUID.class),
                                                r.getObject("level_id", UUID.class),
                                                r.getString("version"),
                                                r.getString("content_digest"),
                                                r.getLong("word_count"),
                                                r.getLong("character_count"),
                                                r.getLong("link_count"),
                                                r.getObject("text_decision_id", UUID.class)),
                                release)
                        .stream()
                        .findFirst();
        if (found.isEmpty()) return Optional.empty();
        var v = found.get();
        // Bounded first runtime; do not silently truncate an eligible release.
        if (v.words() > 10000 || v.characters() > 10000 || v.links() > 50000)
            throw failure(Kind.UNAVAILABLE, "Package exceeds local runtime limits");
        var assets =
                jdbc.query(
                        """
SELECT asset_id,row_version,format,sha256,size_bytes,decision_id,allowed
FROM offline_release_asset_policy WHERE release_id=? ORDER BY asset_id LIMIT 20001
""",
                        (r, i) ->
                                new Asset(
                                        r.getObject(1, UUID.class),
                                        r.getLong(2),
                                        r.getString(3),
                                        r.getString(4),
                                        r.getLong(5),
                                        r.getObject(6, UUID.class),
                                        r.getBoolean(7)),
                        release);
        if (assets.size() > 20000) throw failure(Kind.UNAVAILABLE, "Package exceeds asset limit");
        if (assets.stream().anyMatch(a -> !a.allowed() || a.decision() == null))
            return Optional.empty();
        var coverage =
                jdbc.queryForObject(
                        """
SELECT count(DISTINCT entity_id) FILTER (WHERE entity_type='WORD' AND media_type='AUDIO' AND is_default) AS audio,
 count(DISTINCT entity_id) FILTER (WHERE entity_type='CHARACTER' AND media_type='STROKE_DATA') AS stroke
FROM offline_release_media WHERE release_id=?
""",
                        (r, i) -> new long[] {r.getLong("audio"), r.getLong("stroke")},
                        release);
        if (coverage == null || coverage[0] != v.words() || coverage[1] != v.characters())
            return Optional.empty();
        StringBuilder identity =
                new StringBuilder(v.id() + ":" + v.digest() + ":" + v.textDecision() + "\n");
        for (var a : assets)
            identity.append(a.id())
                    .append(':')
                    .append(a.rowVersion())
                    .append(':')
                    .append(a.decision())
                    .append(':')
                    .append(a.format())
                    .append(':')
                    .append(a.sha256())
                    .append(':')
                    .append(a.size())
                    .append('\n');
        return Optional.of(
                new Policy(
                        v,
                        List.copyOf(assets),
                        sha(identity.toString().getBytes(StandardCharsets.UTF_8))));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot(UUID release) {
        var p =
                policy(release)
                        .orElseThrow(() -> failure(Kind.NOT_FOUND, "Offline content unavailable"));
        var entries = new TreeMap<String, byte[]>();
        entries.put(
                "words.json",
                array(
                        """
SELECT jsonb_build_object('id',w.word_id,'revisionNo',w.revision_no,'hanzi',w.hanzi,
 'traditional',w.traditional,'pinyin',w.pinyin,'meaningVi',w.meaning_vi,'meaningEn',w.meaning_en,
 'notes',w.notes,'partOfSpeech',to_jsonb(w.part_of_speech),
 'examples',coalesce((SELECT jsonb_agg(jsonb_build_object('position',e.position,'hanzi',e.hanzi,
 'pinyin',e.pinyin,'meaningVi',e.meaning_vi,'meaningEn',e.meaning_en) ORDER BY e.position)
 FROM word_revision_examples e WHERE e.word_id=w.word_id AND e.revision_no=w.revision_no),'[]'::jsonb))
FROM release_words p JOIN word_revisions w ON w.word_id=p.word_id AND w.revision_no=p.revision_no
WHERE p.release_id=? ORDER BY w.word_id
""",
                        release,
                        p.release().words()));
        entries.put(
                "characters.json",
                array(
                        """
SELECT jsonb_build_object('id',c.character_id,'revisionNo',c.revision_no,'hanzi',c.hanzi,
 'traditional',c.traditional,'readings',c.readings,'meaningVi',c.meaning_vi,'strokeCount',c.stroke_count,
 'radical',c.radical,'notes',c.notes)
FROM visible_catalog_characters c WHERE c.release_id=? ORDER BY c.character_id
""",
                        release,
                        p.release().characters()));
        entries.put(
                "links.json",
                array(
                        """
SELECT jsonb_build_object('wordId',w.word_id,'wordRevisionNo',w.revision_no,'position',l.position,
 'characterId',l.character_id,'characterRevisionNo',l.character_revision_no,'reading',l.reading)
FROM release_words w JOIN word_character_links l ON l.word_id=w.word_id AND l.revision_no=w.revision_no
JOIN release_character_revisions c ON c.release_id=w.release_id AND c.character_id=l.character_id
 AND c.character_revision_no=l.character_revision_no
WHERE w.release_id=? ORDER BY w.word_id,l.position
""",
                        release,
                        p.release().links()));
        entries.put(
                "taxonomy.json",
                array(
                        """
SELECT jsonb_build_object('levelId',v.level_id,'name',v.name,'description',v.description,
 'curriculumId',v.curriculum_id,'sortOrder',v.sort_order,
 'topics',coalesce((SELECT jsonb_agg(jsonb_build_object('id',t.id,'name',t.name,'sortOrder',t.sort_order)
 ORDER BY t.sort_order,t.id) FROM visible_catalog_topics t WHERE t.release_id=v.release_id),'[]'::jsonb),
 'memberships',coalesce((SELECT jsonb_agg(jsonb_build_object('wordId',m.word_id,'topicId',m.topic_id)
 ORDER BY m.word_id,m.topic_id) FROM release_word_topics m WHERE m.release_id=v.release_id),'[]'::jsonb))
FROM visible_catalog_levels v WHERE v.release_id=?
""",
                        release,
                        1));
        entries.put(
                "media-manifest.json",
                array(
                        """
SELECT jsonb_build_object('entityType',m.entity_type,'entityId',m.entity_id,'revisionNo',m.revision_no,
 'assetId',m.asset_id,'mediaType',m.media_type,'reading',m.reading,'locale',m.locale,
 'isDefault',m.is_default,'position',m.position,'altText',m.alt_text,'strokeVersion',m.stroke_version,
 'format',a.format,'sha256',a.sha256,'sizeBytes',a.size_bytes,
 'path','media/'||a.sha256||'.'||CASE a.format WHEN 'MP3' THEN 'mp3' WHEN 'PNG' THEN 'png'
 WHEN 'JPEG' THEN 'jpg' WHEN 'WEBP' THEN 'webp' ELSE 'json' END)
FROM offline_release_media m JOIN offline_release_asset_policy a ON a.release_id=m.release_id AND a.asset_id=m.asset_id
WHERE m.release_id=? ORDER BY m.entity_type,m.entity_id,m.media_type,m.position,m.reading,m.asset_id,m.association_id
""",
                        release,
                        -1));
        return new Snapshot(p, Map.copyOf(entries));
    }

    private byte[] array(String sql, UUID release, long count) {
        var out = new java.io.ByteArrayOutputStream();
        out.write('[');
        int[] rows = {0};
        jdbc.query(
                sql + " LIMIT 50001",
                (org.springframework.jdbc.core.RowCallbackHandler)
                        r -> {
                            if (++rows[0] > 50000)
                                throw failure(Kind.UNAVAILABLE, "Package row limit exceeded");
                            byte[] data = canonical(parse(r.getString(1)));
                            if ((long) out.size() + data.length + 2 > 32L * 1024 * 1024)
                                throw failure(
                                        Kind.UNAVAILABLE, "Package entry size limit exceeded");
                            if (rows[0] > 1) out.write(',');
                            out.writeBytes(data);
                        },
                release);
        out.write(']');
        if (count >= 0 && rows[0] != count)
            throw failure(Kind.CONFLICT, "Sealed snapshot count mismatch");
        return out.toByteArray();
    }

    private JsonNode parse(String value) {
        try {
            return json.readTree(value);
        } catch (java.io.IOException e) {
            throw failure(Kind.UNAVAILABLE, "Invalid stored JSON");
        }
    }

    private Object sort(JsonNode node) {
        if (node.isObject()) {
            var out = new TreeMap<String, Object>();
            node.fields().forEachRemaining(e -> out.put(e.getKey(), sort(e.getValue())));
            return out;
        }
        if (node.isArray()) {
            var out = new ArrayList<>();
            node.forEach(n -> out.add(sort(n)));
            return out;
        }
        return node;
    }

    private byte[] canonical(Object value) {
        try {
            return json.writeValueAsBytes(sort(json.valueToTree(value)));
        } catch (java.io.IOException e) {
            throw failure(Kind.UNAVAILABLE, "Package serialization failed");
        }
    }

    private Metadata map(java.sql.ResultSet r) throws java.sql.SQLException {
        UUID id = r.getObject("id", UUID.class);
        Map<String, Object> manifest =
                json.convertValue(
                        parse(r.getString("manifest")),
                        new TypeReference<Map<String, Object>>() {});
        return new Metadata(
                id,
                r.getObject("release_id", UUID.class),
                r.getString("archive_sha256"),
                r.getLong("archive_size"),
                manifest,
                "/api/v1/offline/packages/" + id + "/content");
    }

    private static final String META = "id,release_id,archive_sha256,archive_size,manifest";

    @Override
    public Optional<Metadata> existing(UUID release, String digest) {
        return jdbc
                .query(
                        "SELECT "
                                + META
                                + " FROM offline_content_packages WHERE release_id=? AND"
                                + " rights_digest=?",
                        (r, i) -> map(r),
                        release,
                        digest)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Metadata> metadata(UUID id) {
        return jdbc
                .query(
                        "SELECT " + META + " FROM offline_content_packages WHERE id=?",
                        (r, i) -> map(r),
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<Artifact> artifact(UUID id) {
        return jdbc
                .query(
                        "SELECT " + META + ",archive FROM offline_content_packages WHERE id=?",
                        (r, i) -> new Artifact(map(r), r.getBytes("archive")),
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<String> storedRights(UUID id) {
        return jdbc
                .query(
                        "SELECT rights_digest FROM offline_content_packages WHERE id=?",
                        (r, i) -> r.getString(1),
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public Metadata save(Policy p, Metadata m, Instant created, byte[] bytes) {
        jdbc.update(
                """
INSERT INTO offline_content_packages(id,release_id,rights_digest,content_digest,created_at,
 archive_sha256,archive_size,manifest,archive) VALUES (?,?,?,?,?,?,?,?::jsonb,?)
ON CONFLICT(release_id,rights_digest) DO NOTHING
""",
                m.packageId(),
                m.releaseId(),
                p.rightsDigest(),
                p.release().digest(),
                java.sql.Timestamp.from(created),
                m.archiveSha256(),
                m.sizeBytes(),
                new String(canonical(m.manifest()), StandardCharsets.UTF_8),
                bytes);
        return existing(m.releaseId(), p.rightsDigest())
                .orElseThrow(() -> failure(Kind.UNAVAILABLE, "Package store failed"));
    }

    @Override
    public boolean discardCorrupt(UUID id, String rightsDigest, String archiveSha256) {
        return jdbc.update(
                        """
DELETE FROM offline_content_packages
WHERE id=? AND rights_digest=? AND archive_sha256=?
 AND (octet_length(archive)<>archive_size OR encode(sha256(archive),'hex')<>archive_sha256)
""",
                        id,
                        rightsDigest,
                        archiveSha256)
                == 1;
    }

    private static OfflinePackageException failure(Kind kind, String message) {
        return new OfflinePackageException(kind, message);
    }

    public static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
