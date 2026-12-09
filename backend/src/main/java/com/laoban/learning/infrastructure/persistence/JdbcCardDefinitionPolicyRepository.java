package com.laoban.learning.infrastructure.persistence;

import com.laoban.learning.application.model.CardPolicyDtos.CardVersionView;
import com.laoban.learning.application.model.CardPolicyDtos.CompatibilityDecisionView;
import com.laoban.learning.application.model.CardPolicyDtos.ReviewPolicyView;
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
        Integer maxRev =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) FROM learning_review_policies WHERE policy_id = ?",
                        Integer.class,
                        policyId);
        return (maxRev == null ? 0 : maxRev) + 1;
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
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_review_policies(
                    policy_id, revision_no, algorithm_name, library_pin,
                    target_retention, policy_schema_version, policy_document,
                    semantic_digest, created_by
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
                createdBy);
    }

    @Override
    public Optional<ReviewPolicyView> findReviewPolicy(UUID policyId, int revisionNo) {
        List<ReviewPolicyView> rows =
                jdbc.query(
                        """
                        SELECT policy_id, revision_no, algorithm_name, library_pin,
                               target_retention, policy_schema_version, policy_document,
                               semantic_digest, created_by, created_at
                        FROM learning_review_policies
                        WHERE policy_id = ? AND revision_no = ?
                        """,
                        (rs, rowNum) ->
                                new ReviewPolicyView(
                                        rs.getObject("policy_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getString("algorithm_name"),
                                        rs.getString("library_pin"),
                                        rs.getBigDecimal("target_retention"),
                                        rs.getString("policy_schema_version"),
                                        rs.getString("policy_document"),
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
                        """
                        SELECT count(*) FROM learning_card_definitions
                        WHERE target_id = ? AND direction_code = ?
                        """,
                        Integer.class,
                        targetId,
                        directionCode);
        return count != null && count > 0;
    }

    @Override
    public Optional<UUID> findCardTargetId(UUID cardId) {
        List<UUID> rows =
                jdbc.query(
                        "SELECT target_id FROM learning_card_definitions WHERE id = ?",
                        (rs, rowNum) -> rs.getObject("target_id", UUID.class),
                        cardId);
        return rows.stream().findFirst();
    }

    @Override
    public boolean existsTargetRevision(UUID targetId, int targetRevisionNo) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM learning_target_revisions
                        WHERE target_id = ? AND revision_no = ?
                        """,
                        Integer.class,
                        targetId,
                        targetRevisionNo);
        return count != null && count > 0;
    }

    @Override
    public boolean existsRubricRevisionForTarget(
            UUID rubricId, int rubricRevisionNo, UUID targetId) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM learning_rubric_revisions
                        WHERE rubric_id = ? AND revision_no = ? AND target_id = ?
                        """,
                        Integer.class,
                        rubricId,
                        rubricRevisionNo,
                        targetId);
        return count != null && count > 0;
    }

    @Override
    public int latestCardSemanticVersion(UUID cardId) {
        Integer maxVer =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(semantic_version), 0) FROM learning_card_versions WHERE card_id = ?",
                        Integer.class,
                        cardId);
        return maxVer == null ? 0 : maxVer;
    }

    @Override
    public void insertCardDefinition(
            UUID cardId, UUID targetId, String directionCode, UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_card_definitions(id, target_id, direction_code, created_by)
                VALUES (?, ?, ?, ?)
                """,
                cardId,
                targetId,
                directionCode,
                createdBy);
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
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_card_versions(
                    card_id, semantic_version, target_id, target_revision_no,
                    rubric_id, rubric_revision_no, review_policy_id,
                    review_policy_revision_no, semantic_digest, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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
                createdBy);
    }

    @Override
    public Optional<CardVersionView> findCardVersion(UUID cardId, int semanticVersion) {
        List<CardVersionView> rows =
                jdbc.query(
                        """
                        SELECT v.card_id, v.semantic_version, d.direction_code,
                               v.target_id, v.target_revision_no,
                               v.rubric_id, v.rubric_revision_no,
                               v.review_policy_id, v.review_policy_revision_no,
                               v.semantic_digest, v.created_by, v.created_at
                        FROM learning_card_versions v
                        JOIN learning_card_definitions d ON d.id = v.card_id
                        WHERE v.card_id = ? AND v.semantic_version = ?
                        """,
                        (rs, rowNum) ->
                                new CardVersionView(
                                        rs.getObject("card_id", UUID.class),
                                        rs.getInt("semantic_version"),
                                        rs.getString("direction_code"),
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
                    id, old_card_id, old_semantic_version,
                    new_card_id, new_semantic_version,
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
                        SELECT id, old_card_id, old_semantic_version,
                               new_card_id, new_semantic_version,
                               target_id, old_target_revision_no, new_target_revision_no,
                               outcome, evidence_ref, actor_id, decided_at
                        FROM learning_compatibility_decisions
                        WHERE id = ?
                        """,
                        (rs, rowNum) ->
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
