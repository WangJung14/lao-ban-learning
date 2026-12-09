package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;
import com.laoban.learning.application.model.QuizRubricDtos.TargetRevisionAssessmentSnapshot;
import com.laoban.learning.application.model.QuizRubricDtos.WordAudioAssetVerificationInfo;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuizRubricRepository {
    record RubricHeader(UUID rubricId, UUID targetId, QuestionKind questionKind) {}

    Optional<TargetRevisionAssessmentSnapshot> findTargetAssessmentSnapshot(
            UUID targetId, int targetRevisionNo);

    Optional<WordAudioAssetVerificationInfo> findWordRevisionAudioAsset(
            UUID wordId, int wordRevisionNo, UUID audioAssetId);

    Optional<RubricHeader> findRubricHeader(UUID rubricId);

    int nextRubricRevisionNo(UUID rubricId);

    void insertRubric(UUID rubricId, UUID targetId, QuestionKind kind, UUID actorId);

    void insertRubricRevision(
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
            UUID actorId);

    Optional<RubricRevisionView> findRubricRevision(UUID rubricId, int revisionNo);

    int nextTemplateRevisionNo(UUID templateId);

    void insertQuizTemplate(
            UUID templateId,
            int revisionNo,
            QuestionKind kind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson,
            String semanticDigest,
            UUID actorId);

    Optional<QuizTemplateView> findTemplateRevision(UUID templateId, int revisionNo);
}
