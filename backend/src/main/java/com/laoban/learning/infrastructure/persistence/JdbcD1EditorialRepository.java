package com.laoban.learning.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.port.out.D1EditorialRepository;
import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.D1Editorial.Review;
import com.laoban.learning.infrastructure.json.D1CanonicalJson;
import com.laoban.learning.infrastructure.json.D1PublicationDigests;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcD1EditorialRepository implements D1EditorialRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcD1EditorialRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("D1 editorial evidence requires transaction");
    }

    @Override
    public String contextJson(AuthoringDraft.Snapshot draft) {
        tx();
        // Deterministic authoritative catalog projection. No invented audio attestations.
        String context =
                jdbc.queryForObject(
                        """
SELECT jsonb_build_object(
  'dependency',jsonb_build_object('levelId',s.level_id,'releaseId',s.id,'contentDigest',?::text),
  'kinds',jsonb_build_array('HANZI_TO_MEANING','MEANING_TO_HANZI','HANZI_TO_PINYIN','AUDIO_TO_HANZI'),
  'words',coalesce((SELECT jsonb_agg(jsonb_build_object('id',w.word_id,'revision',w.revision_no,
      'hanzi',r.hanzi) ORDER BY w.word_id)
      FROM release_words w JOIN word_revisions r ON r.word_id=w.word_id AND r.revision_no=w.revision_no
      WHERE w.release_id=s.id),'[]'::jsonb),
  'occurrences',coalesce((SELECT jsonb_agg(jsonb_build_object(
      'word',jsonb_build_object('id',w.word_id,'revision',w.revision_no),'position',l.position,
      'character',jsonb_build_object('id',l.character_id,'revision',l.character_revision_no),
      'hanzi',c.hanzi) ORDER BY w.word_id,l.position)
      FROM release_words w JOIN word_character_links l ON l.word_id=w.word_id AND l.revision_no=w.revision_no
      JOIN characters c ON c.id=l.character_id
      JOIN release_character_revisions p ON p.release_id=w.release_id AND p.character_id=l.character_id
        AND p.character_revision_no=l.character_revision_no WHERE w.release_id=s.id),'[]'::jsonb),
  'assets',coalesce((SELECT jsonb_agg(jsonb_build_object('entityType','WORD','entityId',w.word_id,
      'revisionNo',w.revision_no,'assetId',a.id,'mediaType','AUDIO','reading',m.reading,'locale',m.locale,
      'isDefault',m.is_default,'position',NULL,'altText',NULL,'strokeVersion',NULL,'format',o.format,
      'sha256',o.sha256,'sizeBytes',o.size_bytes,'path','media/'||o.sha256||'.mp3')
      ORDER BY w.word_id,a.id)
      FROM release_words w JOIN word_revision_media m ON m.word_id=w.word_id AND m.revision_no=w.revision_no
      JOIN media_assets a ON a.id=m.asset_id JOIN media_objects o ON o.id=a.object_id
      WHERE w.release_id=s.id AND m.media_type='AUDIO'),'[]'::jsonb),
  'attestations',coalesce((SELECT jsonb_agg(a.asset_ref ORDER BY a.reading_id,a.association_id)
      FROM learning_d1_current_audio_attestations a WHERE a.draft_id=?),'[]'::jsonb))::text
FROM catalog_releases s WHERE s.id=?
""",
                        String.class,
                        draft.dependency().contentDigest(),
                        draft.id(),
                        draft.dependency().releaseId());
        AuthoringDraft.require(
                context != null && context.length() <= 8 * 1024 * 1024,
                "PAYLOAD_TOO_LARGE",
                "Catalog context exceeds bound");
        try {
            return D1CanonicalJson.canonical(mapper.readTree(context));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid catalog context", e);
        }
    }

    @Override
    public String contextDigest(AuthoringDraft.Snapshot draft) {
        String context = contextJson(draft);
        try {
            return D1PublicationDigests.contextDigest(mapper.readTree(context));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid catalog context", e);
        }
    }

    private D1Authoring.Item mapItem(ResultSet r, int i) throws SQLException {
        return new D1Authoring.Item(
                D1Authoring.Collection.valueOf(r.getString("collection")),
                new D1Authoring.Ref(r.getObject("item_id", UUID.class), r.getLong("revision")),
                r.getString("body"),
                r.getString("body_digest"));
    }

    @Override
    public Optional<D1Authoring.Item> item(UUID draft, D1Authoring.Collection collection, UUID id) {
        tx();
        return jdbc
                .query(
                        """
SELECT collection,item_id,revision,body::text,body_digest FROM learning_d1_author_items
WHERE draft_id=? AND collection=? AND item_id=? AND active
""",
                        this::mapItem,
                        draft,
                        collection.name(),
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public List<D1Authoring.Item> allItems(UUID draft) {
        tx();
        long count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_d1_author_items WHERE draft_id=? AND active",
                        Long.class,
                        draft);
        long bytes =
                jdbc.queryForObject(
                        "SELECT coalesce(sum(octet_length(body::text)),0) FROM"
                                + " learning_d1_author_items WHERE draft_id=? AND active",
                        Long.class,
                        draft);
        AuthoringDraft.require(
                count <= 30000 && bytes <= 32L * 1024 * 1024,
                "PAYLOAD_TOO_LARGE",
                "Draft diagnostics exceed bounded test scope");
        return jdbc.query(
                """
SELECT collection,item_id,revision,body::text,body_digest FROM learning_d1_author_items
WHERE draft_id=? AND active ORDER BY collection,item_id
""",
                this::mapItem,
                draft);
    }

    @Override
    public boolean hasAuthored(UUID draft, UUID actor) {
        tx();
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM learning_d1_author_items WHERE draft_id=? AND created_by=?)
""",
                        Boolean.class,
                        draft,
                        actor));
    }

    private Review mapReview(ResultSet r, int i) throws SQLException {
        return new Review(
                r.getObject("id", UUID.class),
                r.getObject("draft_id", UUID.class),
                r.getLong("draft_version"),
                r.getString("subject_key"),
                r.getString("subject"),
                r.getString("body_digest"),
                r.getString("context_digest"),
                r.getObject("reviewer_id", UUID.class),
                r.getString("decision"),
                r.getString("review_digest"),
                r.getBoolean("reviewer_current"));
    }

    private static final String REVIEW_SELECT =
            """
SELECT r.*,EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties d ON d.actor_id=u.id
  WHERE u.id=r.reviewer_id AND u.role='ADMIN' AND u.status='ACTIVE' AND d.duty='EDITORIAL') AS reviewer_current
FROM learning_d1_item_reviews r
""";

    @Override
    public Optional<Review> latest(UUID draft, String key) {
        tx();
        return jdbc
                .query(
                        REVIEW_SELECT
                                + " WHERE r.draft_id=? AND r.subject_key=? ORDER BY r.sequence DESC"
                                + " LIMIT 1",
                        this::mapReview,
                        draft,
                        key)
                .stream()
                .findFirst();
    }

    @Override
    public List<Review> latestForDraft(UUID draft) {
        tx();
        // Latest row for each subject, with current reviewer status; one query for the graph.
        return jdbc.query(
                "SELECT DISTINCT ON (subject_key) latest.* FROM ("
                        + REVIEW_SELECT
                        + " WHERE r.draft_id=?) latest ORDER BY subject_key,sequence DESC LIMIT"
                        + " 40001",
                this::mapReview,
                draft);
    }

    @Override
    public Optional<Review> review(UUID draft, UUID id) {
        tx();
        return jdbc
                .query(REVIEW_SELECT + " WHERE r.draft_id=? AND r.id=?", this::mapReview, draft, id)
                .stream()
                .findFirst();
    }

    @Override
    public void insert(Review r, String evidenceRef) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_d1_item_reviews(id,draft_id,draft_version,subject_key,subject,body_digest,
    context_digest,reviewer_id,decision,review_digest,evidence_ref)
VALUES (?,?,?,?,CAST(? AS jsonb),?,?,?,?,?,?)
""",
                r.id(),
                r.draftId(),
                r.version(),
                r.subjectKey(),
                r.subjectJson(),
                r.bodyDigest(),
                r.contextDigest(),
                r.reviewerId(),
                r.decision(),
                r.reviewDigest(),
                evidenceRef);
    }

    private D1Editorial.RightsDecision mapRights(ResultSet r, int i) throws SQLException {
        return new D1Editorial.RightsDecision(
                r.getObject("id", UUID.class),
                r.getObject("draft_id", UUID.class),
                r.getLong("draft_version"),
                r.getObject("learning_release_id", UUID.class),
                new D1Editorial.DraftPins(
                        r.getString("content_digest"),
                        r.getString("context_digest"),
                        r.getString("review_set_digest")),
                r.getString("status"),
                r.getBoolean("offline_allowed"),
                r.getObject("actor_id", UUID.class),
                r.getObject("previous_id", UUID.class),
                r.getBoolean("actor_current"));
    }

    private static final String RIGHTS_SELECT =
            """
SELECT r.*,EXISTS(SELECT 1 FROM identity_users u JOIN learning_candidate_duties d ON d.actor_id=u.id
    WHERE u.id=r.actor_id AND u.role='ADMIN' AND u.status='ACTIVE' AND d.duty='RIGHTS') AS actor_current
FROM learning_d1_draft_rights r
""";

    @Override
    public Optional<D1Editorial.RightsDecision> latestRights(UUID draft) {
        tx();
        return jdbc
                .query(
                        RIGHTS_SELECT + " WHERE draft_id=? ORDER BY sequence DESC LIMIT 1",
                        this::mapRights,
                        draft)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<D1Editorial.RightsDecision> rights(UUID draft, UUID id) {
        tx();
        return jdbc
                .query(RIGHTS_SELECT + " WHERE draft_id=? AND id=?", this::mapRights, draft, id)
                .stream()
                .findFirst();
    }

    @Override
    public void insertRights(D1Editorial.RightsDecision d, String evidenceRef) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_d1_draft_rights(id,draft_id,draft_version,learning_release_id,content_digest,
    context_digest,review_set_digest,status,offline_allowed,actor_id,evidence_ref,previous_id)
VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
""",
                d.id(),
                d.draftId(),
                d.version(),
                d.learningReleaseId(),
                d.pins().contentDigest(),
                d.pins().contextDigest(),
                d.pins().reviewSetDigest(),
                d.status(),
                d.offlineAllowed(),
                d.actorId(),
                evidenceRef,
                d.previousId());
    }

    @Override
    public void diagnostic(UUID id, UUID draft, long version, UUID actor, String response) {
        tx();
        jdbc.update(
                """
INSERT INTO learning_d1_diagnostic_reports(id,draft_id,draft_version,actor_id,response)
VALUES (?,?,?,?,CAST(? AS jsonb))
""",
                id,
                draft,
                version,
                actor,
                response);
    }

    @Override
    public Optional<String> diagnostic(UUID draft, UUID id) {
        tx();
        return jdbc
                .query(
                        "SELECT response::text FROM learning_d1_diagnostic_reports WHERE draft_id=?"
                                + " AND id=?",
                        (r, i) -> r.getString(1),
                        draft,
                        id)
                .stream()
                .findFirst()
                .map(
                        s -> {
                            try {
                                return D1CanonicalJson.canonical(mapper.readTree(s));
                            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                                throw new IllegalStateException(e);
                            }
                        });
    }
}
