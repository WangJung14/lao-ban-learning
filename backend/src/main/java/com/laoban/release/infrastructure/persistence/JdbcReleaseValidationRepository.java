package com.laoban.release.infrastructure.persistence;

import static com.laoban.release.infrastructure.persistence.ReleaseMembershipSql.MEMBERS;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.release.application.port.out.ReleaseValidationRepository;
import com.laoban.release.domain.ReleaseValidation;
import com.laoban.release.domain.ReleaseValidation.Asset;
import com.laoban.release.domain.ReleaseValidation.Candidate;
import com.laoban.release.domain.ReleaseValidation.CharacterRevision;
import com.laoban.release.domain.ReleaseValidation.Draft;
import com.laoban.release.domain.ReleaseValidation.Link;
import com.laoban.release.domain.ReleaseValidation.Rights;
import com.laoban.release.domain.ReleaseValidation.Word;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

@Repository
public class JdbcReleaseValidationRepository
        implements ReleaseValidationRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcReleaseValidationRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private static UUID id(ResultSet row, String field) throws SQLException {
        return row.getObject(field, UUID.class);
    }

    @Override
    public Optional<Draft> draft(UUID levelId, UUID draftId) {
        return jdbc
                .query(
                        """
SELECT d.release_id,d.level_id,d.row_version,d.target_vocabulary_count,r.version AS release_version,
    (l.archived OR c.archived) AS archived,
    (SELECT id FROM catalog_releases WHERE level_id=l.id AND status='PUBLISHED') AS active_id,
    EXISTS(SELECT 1 FROM content_import_jobs j WHERE j.draft_id=d.release_id
        AND j.status IN ('QUEUED','PROCESSING')) AS import_active
FROM content_level_drafts d
JOIN catalog_releases r ON r.id=d.release_id
JOIN levels l ON l.id=d.level_id JOIN curriculums c ON c.id=l.curriculum_id
WHERE d.level_id=? AND d.release_id=? AND d.closed_at IS NULL AND r.status='DRAFT'
""",
                        (r, i) ->
                                new Draft(
                                        id(r, "release_id"),
                                        id(r, "level_id"),
                                        r.getLong("row_version"),
                                        id(r, "active_id"),
                                        r.getObject("target_vocabulary_count", Integer.class),
                                        r.getBoolean("archived"),
                                        r.getBoolean("import_active"),
                                        r.getString("release_version")),
                        levelId,
                        draftId)
                .stream()
                .findFirst();
    }

    private static final String ELIGIBLE =
            "a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'";

    @Override
    public Candidate candidate(Draft draft) {
        return candidate(draft, false);
    }

    @Override
    public Candidate sealedCandidate(Draft draft) {
        return candidate(draft, true);
    }

    private Candidate candidate(Draft draft, boolean sealed) {
        UUID release = draft.id();
        var words =
                jdbc.query(
                        MEMBERS
                                + """
SELECT w.word_id,w.hanzi,cardinality(w.part_of_speech)>0 AS pos,
    EXISTS(SELECT 1 FROM word_revision_examples e WHERE e.word_id=w.word_id AND e.revision_no=w.revision_no) AS examples,
    EXISTS(SELECT 1 FROM wm m JOIN media_assets a ON a.id=m.asset_id
        WHERE m.word_id=w.word_id AND m.media_type='AUDIO' AND m.is_default AND
"""
                                + ELIGIBLE
                                + """
    ) AS default_audio,
    EXISTS(SELECT 1 FROM wm m WHERE m.word_id=w.word_id AND m.media_type='IMAGE') AS image
FROM rw JOIN word_revisions w USING(word_id,revision_no) ORDER BY w.word_id
""",
                        (r, i) ->
                                new Word(
                                        id(r, "word_id"),
                                        r.getString("hanzi"),
                                        r.getBoolean("default_audio"),
                                        r.getBoolean("examples"),
                                        r.getBoolean("pos"),
                                        r.getBoolean("image")),
                        release);
        var links =
                jdbc.query(
                        MEMBERS
                                + """
SELECT l.word_id,l.position,l.character_id,l.character_revision_no,c.hanzi,l.reading,
    EXISTS(SELECT 1 FROM jsonb_array_elements(CASE WHEN jsonb_typeof(v.readings)='array'
        THEN v.readings ELSE '[]'::jsonb END) e WHERE e->>'pinyin'=l.reading) AS reading_exists
FROM links l JOIN characters c ON c.id=l.character_id
JOIN character_revisions v ON v.character_id=l.character_id AND v.revision_no=l.character_revision_no
ORDER BY l.word_id,l.position
""",
                        (r, i) ->
                                new Link(
                                        id(r, "word_id"),
                                        r.getInt("position"),
                                        id(r, "character_id"),
                                        r.getInt("character_revision_no"),
                                        r.getString("hanzi"),
                                        r.getString("reading"),
                                        r.getBoolean("reading_exists")),
                        release);
        var characters =
                jdbc.query(
                        MEMBERS
                                + """
SELECT cr.character_id,cr.character_revision_no,
    EXISTS(SELECT 1 FROM cm m JOIN media_assets a ON a.id=m.asset_id
        WHERE m.character_id=cr.character_id AND m.revision_no=cr.character_revision_no
          AND m.media_type='STROKE_DATA' AND
"""
                                + ELIGIBLE
                                + """
    ) AS stroke,
    EXISTS(SELECT 1 FROM cm m WHERE m.character_id=cr.character_id AND m.revision_no=cr.character_revision_no
        AND m.media_type='AUDIO') AS audio
FROM cr ORDER BY cr.character_id,cr.character_revision_no
""",
                        (r, i) ->
                                new CharacterRevision(
                                        id(r, "character_id"),
                                        r.getInt("character_revision_no"),
                                        r.getBoolean("stroke"),
                                        r.getBoolean("audio")),
                        release);
        var assets =
                jdbc.query(
                        MEMBERS
                                + """
SELECT a.id,a.row_version,a.status,a.review_status,a.rights_status,o.format,o.sha256,o.size_bytes
FROM asset_ids x JOIN media_assets a ON a.id=x.asset_id JOIN media_objects o ON o.id=a.object_id
ORDER BY a.id
""",
                        (r, i) ->
                                new Asset(
                                        id(r, "id"),
                                        r.getLong("row_version"),
                                        r.getString("format"),
                                        r.getString("sha256"),
                                        r.getLong("size_bytes"),
                                        r.getString("status"),
                                        r.getString("review_status"),
                                        r.getString("rights_status")),
                        release);
        String missingTopics =
                sealed
                        ? """
SELECT DISTINCT m.topic_id FROM release_word_topics m LEFT JOIN published_topic_snapshots t
    ON t.release_id=m.release_id AND t.topic_id=m.topic_id
WHERE m.release_id=? AND t.topic_id IS NULL ORDER BY m.topic_id
"""
                        : """
SELECT DISTINCT m.topic_id FROM release_word_topics m LEFT JOIN content_topic_drafts t
    ON t.release_id=m.release_id AND t.topic_id=m.topic_id
WHERE m.release_id=? AND (t.topic_id IS NULL OR t.archived) ORDER BY m.topic_id
""";
        var topics = jdbc.query(missingTopics, (r, i) -> id(r, "topic_id"), release);
        return new Candidate(
                draft, canonicalContent(release, sealed), words, links, characters, assets, topics);
    }

    @Override
    public String draftContentDigest(UUID releaseId) {
        return ReleaseValidation.digest(canonicalContent(releaseId, false));
    }

    private String canonicalContent(UUID release, boolean sealed) {
        String metadata =
                sealed
                        ? """
JOIN published_level_snapshots d ON d.release_id=r.id
"""
                        : """
JOIN content_level_drafts d ON d.release_id=r.id
JOIN levels l ON l.id=d.level_id
""";
        String levelId = sealed ? "d.level_id" : "l.id";
        String curriculumId = sealed ? "d.curriculum_id" : "l.curriculum_id";
        String levelCode = sealed ? "d.code" : "l.code";
        String topicSource =
                sealed
                        ? "published_topic_snapshots t WHERE t.release_id=r.id"
                        : "content_topic_drafts t WHERE t.release_id=r.id AND NOT t.archived";
        String content =
                jdbc.queryForObject(
                        MEMBERS
                                + """
SELECT jsonb_build_object(
    'schemaVersion',1,'policyVersion',1,'releaseId',r.id,'version',r.version,
    'level',jsonb_build_object('id',%s,'curriculumId',%s,'code',%s,
        'name',d.name,'description',d.description,'sortOrder',d.sort_order,'targetCount',d.target_vocabulary_count),
    'topics',coalesce((SELECT jsonb_agg(jsonb_build_object('id',t.topic_id,'code',t.code,
        'name',t.name,'nameZh',t.name_zh,'description',t.description,'sortOrder',t.sort_order)
        ORDER BY t.topic_id) FROM %s),'[]'::jsonb),
    'memberships',coalesce((SELECT jsonb_agg(jsonb_build_array(m.word_id,m.topic_id) ORDER BY m.word_id,m.topic_id)
        FROM release_word_topics m WHERE m.release_id=r.id),'[]'::jsonb),
    'words',coalesce((SELECT jsonb_agg(jsonb_build_array(word_id,revision_no) ORDER BY word_id) FROM rw),'[]'::jsonb),
    'links',coalesce((SELECT jsonb_agg(jsonb_build_array(word_id,revision_no,position,character_id,character_revision_no,reading)
        ORDER BY word_id,position) FROM links),'[]'::jsonb),
    'wordMedia',coalesce((SELECT jsonb_agg(jsonb_build_array(word_id,revision_no,asset_id,media_type,reading,locale,is_default,position,alt_text)
        ORDER BY word_id,id) FROM wm),'[]'::jsonb),
    'characterMedia',coalesce((SELECT jsonb_agg(jsonb_build_array(character_id,revision_no,asset_id,media_type,reading,locale,is_default,stroke_version)
        ORDER BY character_id,revision_no,id) FROM cm),'[]'::jsonb),
    'objects',coalesce((SELECT jsonb_agg(jsonb_build_array(a.id,o.format,o.sha256,o.size_bytes)
        ORDER BY a.id) FROM asset_ids x JOIN media_assets a ON a.id=x.asset_id
        JOIN media_objects o ON o.id=a.object_id),'[]'::jsonb)
)::text
FROM catalog_releases r %s WHERE r.id=?
"""
                                        .formatted(
                                                levelId,
                                                curriculumId,
                                                levelCode,
                                                topicSource,
                                                metadata),
                        String.class,
                        release,
                        release);
        return canonical(content);
    }

    // Sort JSON object keys recursively; arrays already have explicit SQL ordering.
    private String canonical(String content) {
        try {
            return json.writeValueAsString(sorted(json.readTree(content)));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid internal release projection", e);
        }
    }

    private JsonNode sorted(JsonNode value) {
        if (value.isObject()) {
            var result = json.createObjectNode();
            var keys = new TreeSet<String>();
            value.fieldNames().forEachRemaining(keys::add);
            keys.forEach(key -> result.set(key, sorted(value.get(key))));
            return result;
        }
        if (value.isArray()) {
            var result = json.createArrayNode();
            value.forEach(item -> result.add(sorted(item)));
            return result;
        }
        return value;
    }

    @Override
    public Optional<Rights> rights(UUID releaseId, String contentDigest) {
        return jdbc
                .query(
                        """
SELECT id,status,offline_allowed FROM release_distribution_decisions
WHERE release_id=? AND content_digest=? ORDER BY decision_sequence DESC LIMIT 1
""",
                        (r, i) ->
                                new Rights(
                                        id(r, "id"),
                                        r.getString("status"),
                                        r.getBoolean("offline_allowed")),
                        releaseId,
                        contentDigest)
                .stream()
                .findFirst();
    }

}
