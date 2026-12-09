package com.laoban.learning.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;
import com.laoban.learning.application.model.QuizRubricDtos.TargetRevisionAssessmentSnapshot;
import com.laoban.learning.application.model.QuizRubricDtos.WordAudioAssetVerificationInfo;
import com.laoban.learning.application.port.out.QuizRubricRepository;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcQuizRubricRepository implements QuizRubricRepository {
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public JdbcQuizRubricRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<TargetRevisionAssessmentSnapshot> findTargetAssessmentSnapshot(
            UUID targetId, int targetRevisionNo) {
        List<TargetRevisionAssessmentSnapshot> rows =
                jdbc.query(
                        """
                        SELECT tr.target_id, tr.revision_no, tr.word_id, tr.word_revision_no,
                               wr.hanzi, tr.sense_gloss_vi, tr.canonical_reading
                        FROM learning_target_revisions tr
                        JOIN word_revisions wr
                          ON wr.word_id = tr.word_id AND wr.revision_no = tr.word_revision_no
                        WHERE tr.target_id = ? AND tr.revision_no = ?
                        """,
                        (rs, i) ->
                                new TargetRevisionAssessmentSnapshot(
                                        rs.getObject("target_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getObject("word_id", UUID.class),
                                        rs.getInt("word_revision_no"),
                                        rs.getString("hanzi"),
                                        rs.getString("sense_gloss_vi"),
                                        rs.getString("canonical_reading")),
                        targetId,
                        targetRevisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<WordAudioAssetVerificationInfo> findWordRevisionAudioAsset(
            UUID wordId, int wordRevisionNo, UUID audioAssetId) {
        List<WordAudioAssetVerificationInfo> rows =
                jdbc.query(
                        """
                        SELECT ma.id, wrm.reading, ma.status, ma.review_status, ma.rights_status,
                               mo.sha256, mo.size_bytes, mo.storage_key
                        FROM word_revision_media wrm
                        JOIN media_assets ma ON ma.id = wrm.asset_id AND ma.media_type = wrm.media_type
                        JOIN media_objects mo ON mo.id = ma.object_id
                        WHERE wrm.word_id = ? AND wrm.revision_no = ?
                          AND wrm.asset_id = ? AND wrm.media_type = 'AUDIO'
                        """,
                        (rs, i) ->
                                new WordAudioAssetVerificationInfo(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("reading"),
                                        rs.getString("status"),
                                        rs.getString("review_status"),
                                        rs.getString("rights_status"),
                                        rs.getString("sha256"),
                                        rs.getLong("size_bytes"),
                                        rs.getString("storage_key")),
                        wordId,
                        wordRevisionNo,
                        audioAssetId);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<RubricHeader> findRubricHeader(UUID rubricId) {
        List<RubricHeader> rows =
                jdbc.query(
                        "SELECT id, target_id, question_kind FROM learning_rubrics WHERE id = ?",
                        (rs, i) ->
                                new RubricHeader(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("target_id", UUID.class),
                                        QuestionKind.valueOf(rs.getString("question_kind"))),
                        rubricId);
        return rows.stream().findFirst();
    }

    @Override
    public int nextRubricRevisionNo(UUID rubricId) {
        Integer next =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) + 1 FROM learning_rubric_revisions"
                                + " WHERE rubric_id = ?",
                        Integer.class,
                        rubricId);
        return next == null ? 1 : next;
    }

    @Override
    public void insertRubric(UUID rubricId, UUID targetId, QuestionKind kind, UUID actorId) {
        jdbc.update(
                """
                INSERT INTO learning_rubrics(id, target_id, question_kind, created_by)
                VALUES (?, ?, ?, ?)
                """,
                rubricId,
                targetId,
                kind.name(),
                actorId);
    }

    @Override
    public void insertRubricRevision(
            UUID rubricId,
            int revisionNo,
            UUID targetId,
            int targetRevisionNo,
            UUID wordId,
            Integer wordRevisionNo,
            QuestionKind kind,
            String normalizationVersion,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId,
            String semanticDigest,
            UUID actorId) {
        String audioMediaType = audioAssetId == null ? null : "AUDIO";
        jdbc.update(
                """
                INSERT INTO learning_rubric_revisions(
                    rubric_id, revision_no, target_id, target_revision_no,
                    word_id, word_revision_no,
                    question_kind, normalization_version,
                    accepted_answers, options_bundle,
                    audio_asset_id, audio_media_type, semantic_digest, created_by
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?)
                """,
                new Object[] {
                    rubricId,
                    revisionNo,
                    targetId,
                    targetRevisionNo,
                    wordId,
                    wordRevisionNo,
                    kind.name(),
                    normalizationVersion,
                    toJson(acceptedAnswers),
                    toJson(optionsBundle),
                    audioAssetId,
                    audioMediaType,
                    semanticDigest,
                    actorId
                },
                new int[] {
                    Types.OTHER,
                    Types.INTEGER,
                    Types.OTHER,
                    Types.INTEGER,
                    Types.OTHER,
                    Types.INTEGER,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.OTHER,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.OTHER
                });
    }

    @Override
    public Optional<RubricRevisionView> findRubricRevision(UUID rubricId, int revisionNo) {
        List<RubricRevisionView> rows =
                jdbc.query(
                        """
                        SELECT rubric_id, revision_no, target_id, target_revision_no,
                               question_kind, normalization_version,
                               accepted_answers::text AS accepted_json,
                               options_bundle::text AS options_json,
                               audio_asset_id, semantic_digest, created_by, created_at
                        FROM learning_rubric_revisions
                        WHERE rubric_id = ? AND revision_no = ?
                        """,
                        (rs, i) ->
                                new RubricRevisionView(
                                        rs.getObject("rubric_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getObject("target_id", UUID.class),
                                        rs.getInt("target_revision_no"),
                                        QuestionKind.valueOf(rs.getString("question_kind")),
                                        rs.getString("normalization_version"),
                                        fromJsonList(rs.getString("accepted_json")),
                                        fromJsonList(rs.getString("options_json")),
                                        rs.getObject("audio_asset_id", UUID.class),
                                        rs.getString("semantic_digest"),
                                        rs.getObject("created_by", UUID.class),
                                        rs.getTimestamp("created_at").toInstant()),
                        rubricId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    @Override
    public int nextTemplateRevisionNo(UUID templateId) {
        Integer next =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(revision_no), 0) + 1 FROM learning_quiz_templates"
                                + " WHERE template_id = ?",
                        Integer.class,
                        templateId);
        return next == null ? 1 : next;
    }

    @Override
    public void insertQuizTemplate(
            UUID templateId,
            int revisionNo,
            QuestionKind kind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson,
            String semanticDigest,
            UUID actorId) {
        jdbc.update(
                """
                INSERT INTO learning_quiz_templates(
                    template_id, revision_no, mode, question_kind, generator_version,
                    rubric_id, rubric_revision_no,
                    stimulus_contract, distractor_policy, semantic_digest, created_by
                )
                VALUES (?, ?, 'M1_PRACTICE', ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?)
                """,
                templateId,
                revisionNo,
                kind.name(),
                generatorVersion,
                rubricId,
                rubricRevisionNo,
                stimulusContractJson,
                distractorPolicyJson,
                semanticDigest,
                actorId);
    }

    @Override
    public Optional<QuizTemplateView> findTemplateRevision(UUID templateId, int revisionNo) {
        List<QuizTemplateView> rows =
                jdbc.query(
                        """
                        SELECT template_id, revision_no, mode, question_kind, generator_version,
                               rubric_id, rubric_revision_no,
                               stimulus_contract::text AS stimulus_json,
                               distractor_policy::text AS distractor_json,
                               semantic_digest, created_by, created_at
                        FROM learning_quiz_templates
                        WHERE template_id = ? AND revision_no = ?
                        """,
                        (rs, i) ->
                                new QuizTemplateView(
                                        rs.getObject("template_id", UUID.class),
                                        rs.getInt("revision_no"),
                                        rs.getString("mode"),
                                        QuestionKind.valueOf(rs.getString("question_kind")),
                                        rs.getString("generator_version"),
                                        rs.getObject("rubric_id", UUID.class),
                                        rs.getInt("rubric_revision_no"),
                                        rs.getString("stimulus_json"),
                                        rs.getString("distractor_json"),
                                        rs.getString("semantic_digest"),
                                        rs.getObject("created_by", UUID.class),
                                        rs.getTimestamp("created_at").toInstant()),
                        templateId,
                        revisionNo);
        return rows.stream().findFirst();
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize JSON list", ex);
        }
    }

    private List<String> fromJsonList(String json) {
        try {
            return List.copyOf(objectMapper.readValue(json, STRING_LIST_TYPE));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize JSON list", ex);
        }
    }
}
