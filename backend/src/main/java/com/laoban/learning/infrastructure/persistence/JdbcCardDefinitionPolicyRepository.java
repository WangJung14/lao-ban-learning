package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;
import com.laoban.learning.application.model.CardPolicyDtos.TargetRevisionSemantics;
import com.laoban.learning.application.port.out.CardDefinitionPolicyRepository;
import com.laoban.learning.domain.CardPolicyDomainRules.CompatibilityOutcome;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCardDefinitionPolicyRepository implements CardDefinitionPolicyRepository {
    private final JdbcTemplate jdbc;

    public JdbcCardDefinitionPolicyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int nextPolicyRevisionNo(UUID policyId) {
        Integer next =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) + 1 FROM learning_review_policies"
                                + " WHERE policy_id = ?",
                        Integer.class,
                        policyId);
        return next == null ? 1 : next;
    }

    @Override
    public void insertReviewPolicy(
            UUID policyId,
            int revisionNo,
            String algorithmName,
            String libraryPin,
            BigDecimal targetRetention,
            String policySchemaVersion,
            String policyDocumentJson,
            String semanticDigest,
            UUID actorId) {
        jdbc.update(
                """
                INSERT INTO learning_review_policies(
                    policy_id, revision_no, algorithm_name, library_pin, target_retention,
                    policy_schema_version, policy_document, semantic_digest, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                """,
                policyId,
                revisionNo,
                algorithmName,
                libraryPin,
                targetRetention,
                policySchemaVersion,
                policyDocumentJson,
                semanticDigest,
                actorId);
    }

    @Override
    public Optional<ReviewPolicyView> findReviewPolicy(UUID policyId, int revisionNo) {
        List<ReviewPolicyView> rows =
                jdbc.query(
                        """
                        SELECT policy_id, revision_no, algorithm_name, library_pin, target_retention,
                               policy_schema_version, policy_document::text AS policy_json,
                               semantic_digest, created_by, created_at
                        FROM learning_review_policies
                        WHERE policy_id = ? AND revision_no = ?
                        """,
                        (rs, i) ->
                                new ReviewPolicyView(
                                        rs.getObject("policy_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getString("algorithm_name"),
                                        rs.getString("library_pin"),
                                        rs.getBigDecimal("target_retention"),
                                        rs.getString("policy_schema_version"),
                                        rs.getString("policy_json"),
                                        rs.getString("semantic_digest"),
                                        rs.getObject("created_by", UUID.class),
                                        rs.getTimestamp("created_at").toInstant()),
                        policyId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public boolean existsCardForTargetAndDirection(UUID targetId, String directionCode) {
        Integer count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_card_definitions"
                                + " WHERE target_id = ? AND direction_code = ?",
                        Integer.class,
                        targetId,
                        directionCode);
        return count != null && count > 0;
    }

    @Override
    public Optional<TargetRevisionSemantics> findTargetRevisionSemantics(
            UUID targetId, int revisionNo) {
        List<TargetRevisionSemantics> rows =
                jdbc.query(
                        """
                        SELECT tr.target_id, tr.revision_no, tr.word_id, tr.word_revision_no,
                               t.is_primary, tr.sense_gloss_vi, tr.canonical_reading
                        FROM learning_target_revisions tr
                        JOIN learning_targets t ON t.id = tr.target_id
                        WHERE tr.target_id = ? AND tr.revision_no = ?
                        """,
                        (rs, i) ->
                                new TargetRevisionSemantics(
                                        rs.getObject("target_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getObject("word_id", UUID.class),
                                        rs.getInt("word_revision_no"),
                                        rs.getBoolean("is_primary"),
                                        rs.getString("sense_gloss_vi"),
                                        rs.getString("canonical_reading")),
                        targetId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public boolean existsRecognitionRubricRevisionForTargetRevision(
            UUID rubricId, int rubricRevisionNo, UUID targetId, int targetRevisionNo) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*)
                        FROM learning_rubric_revisions
                        WHERE rubric_id = ? AND revision_no = ?
                          AND target_id = ? AND target_revision_no = ?
                          AND question_kind = 'HANZI_TO_MEANING'
                        """,
                        Integer.class,
                        rubricId,
                        rubricRevisionNo,
                        targetId,
                        targetRevisionNo);
        return count != null && count > 0;
    }

    @Override
    public boolean existsReviewPolicy(UUID policyId, int revisionNo) {
        Integer count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM learning_review_policies"
                                + " WHERE policy_id = ? AND revision_no = ?",
                        Integer.class,
                        policyId,
                        revisionNo);
        return count != null && count > 0;
    }

    @Override
    public void insertCardDefinition(
            UUID cardId, UUID targetId, String directionCode, UUID actorId) {
        jdbc.update(
                """
                INSERT INTO learning_card_definitions(
                    id, target_id, target_is_primary, direction_code, created_by
                )
                VALUES (?, ?, true, ?, ?)
                """,
                cardId,
                targetId,
                directionCode,
                actorId);
    }

    @Override
    public void insertCardVersion(
            UUID cardId,
            int semanticVersion,
            UUID targetId,
            int targetRevisionNo,
            UUID rubricId,
            int rubricRevisionNo,
            UUID reviewPolicyId,
            int reviewPolicyRevisionNo,
            String semanticDigest,
            UUID actorId) {
        jdbc.update(
                """
                INSERT INTO learning_card_versions(
                    card_id, semantic_version, target_id, target_revision_no,
                    rubric_id, rubric_revision_no, rubric_question_kind,
                    review_policy_id, review_policy_revision_no,
                    semantic_digest, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, 'HANZI_TO_MEANING', ?, ?, ?, ?)
                """,
                cardId,
                semanticVersion,
                targetId,
                targetRevisionNo,
                rubricId,
                rubricRevisionNo,
                reviewPolicyId,
                reviewPolicyRevisionNo,
                semanticDigest,
                actorId);
    }

    @Override
    public Optional<CardVersionView> findCardVersion(UUID cardId, int semanticVersion) {
        List<CardVersionView> rows =
                jdbc.query(
                        """
                        SELECT card_id, semantic_version, target_id, target_revision_no,
                               rubric_id, rubric_revision_no,
                               review_policy_id, review_policy_revision_no,
                               semantic_digest, created_by, created_at
                        FROM learning_card_versions
                        WHERE card_id = ? AND semantic_version = ?
                        """,
                        (rs, i) ->
                                new CardVersionView(
                                        rs.getObject("card_id", UUID.class),
                                        rs.getInt("semantic_version"),
                                        rs.getObject("target_id", UUID.class),
                                        rs.getInt("target_revision_no"),
                                        rs.getObject("rubric_id", UUID.class),
                                        rs.getInt("rubric_revision_no"),
                                        rs.getObject("review_policy_id", UUID.class),
                                        rs.getInt("review_policy_revision_no"),
                                        rs.getString("semantic_digest"),
                                        rs.getObject("created_by", UUID.class),
                                        rs.getTimestamp("created_at").toInstant()),
                        cardId,
                        semanticVersion);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<UUID> findCardTargetId(UUID cardId) {
        List<UUID> rows =
                jdbc.query(
                        "SELECT target_id FROM learning_card_definitions WHERE id = ?",
                        (rs, i) -> rs.getObject("target_id", UUID.class),
                        cardId);
        return rows.stream().findFirst();
    }

    @Override
    public int latestCardSemanticVersion(UUID cardId) {
        Integer max =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(semantic_version), 0) FROM learning_card_versions"
                                + " WHERE card_id = ?",
                        Integer.class,
                        cardId);
        return max == null ? 0 : max;
    }

    @Override
    public Optional<Integer> findEffectiveCardTargetRevision(UUID cardId, int semanticVersion) {
        List<Integer> rows =
                jdbc.query(
                        """
                        SELECT GREATEST(
                                   v.target_revision_no,
                                   COALESCE(
                                       (SELECT MAX(d.new_target_revision_no)
                                        FROM learning_compatibility_decisions d
                                        WHERE d.old_card_id = v.card_id
                                          AND d.old_semantic_version = v.semantic_version
                                          AND d.target_id = v.target_id
                                          AND d.outcome = 'COMPATIBLE_EDITORIAL_REUSE'),
                                       v.target_revision_no)) AS effective_rev
                        FROM learning_card_versions v
                        WHERE v.card_id = ? AND v.semantic_version = ?
                        """,
                        (rs, i) -> rs.getInt("effective_rev"),
                        cardId,
                        semanticVersion);
        return rows.stream().findFirst();
    }

    @Override
    public void insertCompatibilityDecision(
            UUID decisionId,
            UUID oldCardId,
            int oldSemanticVersion,
            UUID newCardId,
            int newSemanticVersion,
            UUID targetId,
            int oldTargetRevisionNo,
            int newTargetRevisionNo,
            CompatibilityOutcome outcome,
            String evidenceRef,
            UUID actorId) {
        jdbc.update(
                """
                INSERT INTO learning_compatibility_decisions(
                    id, old_card_id, old_semantic_version, new_card_id, new_semantic_version,
                    target_id, old_target_revision_no, new_target_revision_no,
                    outcome, evidence_ref, actor_id
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                decisionId,
                oldCardId,
                oldSemanticVersion,
                newCardId,
                newSemanticVersion,
                targetId,
                oldTargetRevisionNo,
                newTargetRevisionNo,
                outcome.name(),
                evidenceRef,
                actorId);
    }

    @Override
    public Optional<CompatibilityDecisionView> findCompatibilityDecision(UUID decisionId) {
        List<CompatibilityDecisionView> rows =
                jdbc.query(
                        """
                        SELECT id, old_card_id, old_semantic_version, new_card_id,
                               new_semantic_version, target_id,
                               old_target_revision_no, new_target_revision_no,
                               outcome, evidence_ref, actor_id, decided_at
                        FROM learning_compatibility_decisions
                        WHERE id = ?
                        """,
                        (rs, i) ->
                                new CompatibilityDecisionView(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("old_card_id", UUID.class),
                                        rs.getInt("old_semantic_version"),
                                        rs.getObject("new_card_id", UUID.class),
                                        rs.getInt("new_semantic_version"),
                                        rs.getObject("target_id", UUID.class),
                                        rs.getInt("old_target_revision_no"),
                                        rs.getInt("new_target_revision_no"),
                                        CompatibilityOutcome.valueOf(rs.getString("outcome")),
                                        rs.getString("evidence_ref"),
                                        rs.getObject("actor_id", UUID.class),
                                        rs.getTimestamp("decided_at").toInstant()),
                        decisionId);
        return rows.stream().findFirst();
    }
}
