package com.laoban.learning.infrastructure.persistence;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.laoban.learning.application.port.out.D1MaterializationRepository;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.D1Materialization.Plan;
import com.laoban.learning.domain.D1Materialization.Receipt;
import com.laoban.learning.infrastructure.json.D1CanonicalJson;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Repository
public class JdbcD1MaterializationRepository implements D1MaterializationRepository {
    private final JdbcTemplate jdbc;

    public JdbcD1MaterializationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Receipt write(Snapshot draft, UUID actor, Plan plan) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Materialization requires one transaction");
        require(plan.pins().fullyReviewed(), "REVIEW_STALE", "Reviewed graph required");
        // Serialize against legacy writes during collision check; no media I/O here.
        jdbc.execute(
                """
LOCK TABLE learning_targets,learning_rubrics,learning_quiz_templates,
 learning_card_definitions,learning_review_policies IN SHARE ROW EXCLUSIVE MODE
""");
        var pins = plan.pins();
        if (draft.closed()) {
            var existing =
                    jdbc.query(
                            """
SELECT m.id FROM learning_d1_materializations m JOIN learning_d1_materialization_seals s ON s.materialization_id=m.id
WHERE m.draft_id=? AND m.draft_version=? AND m.content_digest=? AND m.context_digest=? AND m.review_set_digest=?
""",
                            (r, i) -> r.getObject(1, UUID.class),
                            draft.id(),
                            draft.version(),
                            pins.contentDigest(),
                            pins.contextDigest(),
                            pins.reviewSetDigest());
            require(existing.size() == 1, "VALIDATION_STALE", "Historical materialization missing");
            UUID previous = existing.getFirst();
            rejectLegacyCollisions(previous);
            verifyReviewedBodies(previous);
            return counts(previous);
        }
        UUID id = UUID.randomUUID();
        int inserted =
                jdbc.update(
                        """
INSERT INTO learning_d1_materializations(id,draft_id,draft_version,content_digest,
 context_digest,review_set_digest,actor_id) VALUES (?,?,?,?,?,?,?)
ON CONFLICT(draft_id,draft_version,content_digest,context_digest,review_set_digest) DO NOTHING
""",
                        id,
                        draft.id(),
                        draft.version(),
                        pins.contentDigest(),
                        pins.contextDigest(),
                        pins.reviewSetDigest(),
                        actor);
        if (inserted == 0) {
            UUID previous =
                    jdbc.queryForObject(
                            """
SELECT id FROM learning_d1_materializations WHERE draft_id=? AND draft_version=?
 AND content_digest=? AND context_digest=? AND review_set_digest=?
""",
                            UUID.class,
                            draft.id(),
                            draft.version(),
                            pins.contentDigest(),
                            pins.contextDigest(),
                            pins.reviewSetDigest());
            rejectLegacyCollisions(previous);
            verifyReviewedBodies(previous);
            return counts(previous);
        }
        int members =
                jdbc.update(
                        """
WITH graph AS (SELECT ?::jsonb AS doc),
 items AS (
 SELECT c.key AS kind,r.body FROM graph,jsonb_each(doc) c,
 LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(c.value)='array' THEN c.value ELSE '[]'::jsonb END) r(body)
 WHERE c.key IN ('targets','readings','rubrics','templates','cards','policies','compatibility')
 UNION ALL
 SELECT 'bundles',b.body FROM graph,jsonb_array_elements(doc->'templates') t,
 LATERAL jsonb_array_elements(t->'bundles') b(body)
 ), refs AS (SELECT *,CASE WHEN kind='compatibility' THEN body->'card' ELSE body->'ref' END AS ref FROM items)
INSERT INTO learning_d1_materialized_items(materialization_id,collection,item_id,revision,body,review_id,review_digest)
SELECT ?,kind,(ref->>'id')::uuid,coalesce(ref->>'revision',ref->>'semanticVersion')::bigint,
 body,(body->'review'->>'reviewId')::uuid,body->'review'->>'reviewDigest' FROM refs
""",
                        plan.definitions(),
                        id);
        require(members > 0, "INVALID_CONTENT", "Empty materialization");
        verifyReviewedBodies(id);
        rejectLegacyCollisions(id);
        jdbc.update(
                """
WITH items AS (SELECT * FROM learning_d1_materialized_items WHERE materialization_id=?),
 refs AS (
 SELECT i.*,v.relation,v.kind,v.ref FROM items i CROSS JOIN LATERAL (VALUES
 ('target','targets',i.body->'target'),('reading','readings',i.body->'reading'),
 ('rubric','rubrics',i.body->'rubric'),('policy','policies',i.body->'policy'),
 ('card','cards',CASE WHEN i.collection='compatibility' THEN i.body->'card' END)
 ) v(relation,kind,ref) WHERE jsonb_typeof(v.ref)='object'
 )
INSERT INTO learning_d1_materialized_edges
SELECT materialization_id,collection,item_id,revision,relation,kind,(ref->>'id')::uuid,
 coalesce(ref->>'revision',ref->>'semanticVersion')::bigint FROM refs
UNION
SELECT t.materialization_id,'bundles',(b->'ref'->>'id')::uuid,(b->'ref'->>'revision')::bigint,
 'template','templates',t.item_id,t.revision
 FROM items t,LATERAL jsonb_array_elements(t.body->'bundles') b WHERE t.collection='templates'
UNION
SELECT i.materialization_id,i.collection,i.item_id,i.revision,'option_target','targets',
 (o->'target'->>'id')::uuid,(o->'target'->>'revision')::bigint
 FROM items i,LATERAL jsonb_array_elements(i.body->'options') o
 WHERE i.collection='bundles' AND jsonb_typeof(o->'target')='object'
""",
                id);
        Boolean wrongParent =
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM learning_d1_materialized_edges e
 JOIN learning_d1_materialized_items i ON i.materialization_id=e.materialization_id
 AND i.collection=e.from_collection AND i.item_id=e.from_id AND i.revision=e.from_revision
 JOIN learning_d1_item_reviews r ON r.id=i.review_id
 WHERE e.materialization_id=? AND e.relation='template'
 AND (r.subject->'template'->>'id' IS DISTINCT FROM e.to_id::text
 OR r.subject->'template'->>'revision' IS DISTINCT FROM e.to_revision::text))
""",
                        Boolean.class,
                        id);
        require(
                !Boolean.TRUE.equals(wrongParent),
                "REVIEW_STALE",
                "Bundle review belongs to another template");
        var receipt = counts(id);
        jdbc.update(
                """
INSERT INTO learning_d1_materialization_seals(materialization_id,member_count,edge_count)
VALUES (?,?,?)
""",
                id,
                receipt.members(),
                receipt.edges());
        return receipt;
    }

    private void rejectLegacyCollisions(UUID id) {
        Boolean collision =
                jdbc.queryForObject(
                        """
SELECT EXISTS(SELECT 1 FROM learning_d1_materialized_items i WHERE i.materialization_id=? AND (
 (i.collection='targets' AND EXISTS(SELECT 1 FROM learning_targets t
 WHERE t.id=i.item_id OR (t.word_id::text=i.body->'word'->>'id' AND (t.is_primary OR t.target_code=i.body->>'targetCode'))))
 OR (i.collection='rubrics' AND EXISTS(SELECT 1 FROM learning_rubrics r WHERE r.id=i.item_id))
 OR (i.collection='templates' AND EXISTS(SELECT 1 FROM learning_quiz_templates t WHERE t.template_id=i.item_id))
 OR (i.collection='cards' AND EXISTS(SELECT 1 FROM learning_card_definitions c
 WHERE c.id=i.item_id OR c.target_id::text=i.body->'target'->>'id'))
 OR (i.collection='policies' AND EXISTS(SELECT 1 FROM learning_review_policies p WHERE p.policy_id=i.item_id))
))
""",
                        Boolean.class,
                        id);
        require(
                !Boolean.TRUE.equals(collision),
                "MATERIALIZATION_LEGACY_CONFLICT",
                "Existing Sprint 1 identity requires explicit reconciliation");
    }

    private void verifyReviewedBodies(UUID id) {
        var reviewIds = new java.util.HashSet<UUID>();
        jdbc.query(
                """
SELECT i.body::text AS body,i.review_id,r.body_digest
FROM learning_d1_materialized_items i
JOIN learning_d1_item_reviews r ON r.id=i.review_id
WHERE i.materialization_id=?
""",
                rs -> {
                    var body =
                            (ObjectNode)
                                    D1CanonicalJson.parseStored(
                                            rs.getString("body").getBytes(StandardCharsets.UTF_8));
                    body.remove("review");
                    require(
                            reviewIds.add(rs.getObject("review_id", UUID.class))
                                    && D1CanonicalJson.digest(body)
                                            .equals(rs.getString("body_digest")),
                            "REVIEW_STALE",
                            "Materialized content differs from approved body");
                },
                id);
    }

    private Receipt counts(UUID id) {
        return new Receipt(
                id,
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_d1_materialized_items WHERE"
                                + " materialization_id=?",
                        Integer.class,
                        id),
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_d1_materialized_edges WHERE"
                                + " materialization_id=?",
                        Integer.class,
                        id));
    }
}
