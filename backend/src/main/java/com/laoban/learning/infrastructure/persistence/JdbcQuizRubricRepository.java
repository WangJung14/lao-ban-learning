package com.laoban.learning.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;
import com.laoban.learning.application.port.out.QuizRubricRepository;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcQuizRubricRepository implements QuizRubricRepository {
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public JdbcQuizRubricRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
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
    public boolean isEligibleAudioAsset(UUID audioAssetId) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM media_assets
                        WHERE id = ? AND media_type = 'AUDIO'
                          AND status = 'READY'
                          AND review_status = 'APPROVED'
                          AND rights_status = 'CLEARED'
                        """,
                        Integer.class,
                        audioAssetId);
        return count != null && count > 0;
    }

    @Override
    public Optional<RubricHeader> findRubricHeader(UUID rubricId) {
        List<RubricHeader> rows =
                jdbc.query(
                        "SELECT id, target_id, question_kind FROM learning_rubrics WHERE id = ?",
                        (rs, rowNum) ->
                                new RubricHeader(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("target_id", UUID.class),
                                        QuestionKind.valueOf(rs.getString("question_kind"))),
                        rubricId);
        return rows.stream().findFirst();
    }

    @Override
    public int nextRubricRevisionNo(UUID rubricId) {
        Integer maxRev =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) FROM learning_rubric_revisions WHERE rubric_id = ?",
                        Integer.class,
                        rubricId);
        return (maxRev == null ? 0 : maxRev) + 1;
    }

    @Override
    public int nextTemplateRevisionNo(UUID templateId) {
        Integer maxRev =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) FROM learning_quiz_templates WHERE template_id = ?",
                        Integer.class,
                        templateId);
        return (maxRev == null ? 0 : maxRev) + 1;
    }

    @Override
    public void insertRubric(
            UUID rubricId, UUID targetId, QuestionKind questionKind, UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_rubrics(id, target_id, question_kind, created_by)
                VALUES (?, ?, ?, ?)
                """,
                rubricId,
                targetId,
                questionKind.name(),
                createdBy);
    }

    @Override
    public void insertRubricRevision(
            UUID rubricId,
            int revisionNo,
            UUID targetId,
            int targetRevisionNo,
            QuestionKind questionKind,
            String normalizationVersion,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId,
            String semanticDigest,
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_rubric_revisions(
                    rubric_id, revision_no, target_id, target_revision_no,
                    question_kind, normalization_version, accepted_answers,
                    options_bundle, audio_asset_id, audio_media_type,
                    semantic_digest, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?)
                """,
                rubricId,
                revisionNo,
                targetId,
                targetRevisionNo,
                questionKind.name(),
                normalizationVersion,
                toJson(acceptedAnswers),
                toJson(optionsBundle),
                audioAssetId,
                audioAssetId == null ? null : "AUDIO",
                semanticDigest,
                createdBy);
    }

    @Override
    public void insertQuizTemplate(
            UUID templateId,
            int revisionNo,
            QuestionKind questionKind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson,
            String semanticDigest,
            UUID createdBy) {
        jdbc.update(
                """
                INSERT INTO learning_quiz_templates(
                    template_id, revision_no, mode, question_kind,
                    generator_version, rubric_id, rubric_revision_no,
                    stimulus_contract, distractor_policy, semantic_digest, created_by
                )
                VALUES (?, ?, 'M1_PRACTICE', ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?)
                """,
                templateId,
                revisionNo,
                questionKind.name(),
                generatorVersion,
                rubricId,
                rubricRevisionNo,
                stimulusContractJson,
                distractorPolicyJson,
                semanticDigest,
                createdBy);
    }

    @Override
    public Optional<RubricRevisionView> findRubricRevision(UUID rubricId, int revisionNo) {
        List<RubricRevisionView> rows =
                jdbc.query(
                        """
                        SELECT rubric_id, revision_no, target_id, target_revision_no,
                               question_kind, normalization_version, accepted_answers,
                               options_bundle, audio_asset_id, semantic_digest,
                               created_by, created_at
                        FROM learning_rubric_revisions
                        WHERE rubric_id = ? AND revision_no = ?
                        """,
                        this::mapRubricRow,
                        rubricId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<QuizTemplateView> findTemplateRevision(UUID templateId, int revisionNo) {
        List<QuizTemplateView> rows =
                jdbc.query(
                        """
                        SELECT template_id, revision_no, mode, question_kind,
                               generator_version, rubric_id, rubric_revision_no,
                               stimulus_contract, distractor_policy, semantic_digest,
                               created_by, created_at
                        FROM learning_quiz_templates
                        WHERE template_id = ? AND revision_no = ?
                        """,
                        this::mapTemplateRow,
                        templateId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    private RubricRevisionView mapRubricRow(ResultSet rs, int rowNum) throws SQLException {
        return new RubricRevisionView(
                rs.getObject("rubric_id", UUID.class),
                rs.getInt("revision_no"),
                rs.getObject("target_id", UUID.class),
                rs.getInt("target_revision_no"),
                QuestionKind.valueOf(rs.getString("question_kind")),
                rs.getString("normalization_version"),
                fromJsonList(rs.getString("accepted_answers")),
                fromJsonList(rs.getString("options_bundle")),
                rs.getObject("audio_asset_id", UUID.class),
                rs.getString("semantic_digest"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }

    private QuizTemplateView mapTemplateRow(ResultSet rs, int rowNum) throws SQLException {
        return new QuizTemplateView(
                rs.getObject("template_id", UUID.class),
                rs.getInt("revision_no"),
                rs.getString("mode"),
                QuestionKind.valueOf(rs.getString("question_kind")),
                rs.getString("generator_version"),
                rs.getObject("rubric_id", UUID.class),
                rs.getInt("rubric_revision_no"),
                rs.getString("stimulus_contract"),
                rs.getString("distractor_policy"),
                rs.getString("semantic_digest"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant());
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to serialize JSON array", ex);
        }
    }

    private List<String> fromJsonList(String json) {
        try {
            return List.copyOf(objectMapper.readValue(json, STRING_LIST));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to deserialize JSON array", ex);
        }
    }
}
