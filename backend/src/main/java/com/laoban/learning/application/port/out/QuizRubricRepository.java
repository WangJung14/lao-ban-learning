package com.laoban.learning.application.port.out;

import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuizRubricRepository {
    boolean existsTargetRevision(UUID targetId, int targetRevisionNo);

    boolean isEligibleAudioAsset(UUID audioAssetId);

    Optional<RubricHeader> findRubricHeader(UUID rubricId);

    int nextRubricRevisionNo(UUID rubricId);

    int nextTemplateRevisionNo(UUID templateId);

    void insertRubric(UUID rubricId, UUID targetId, QuestionKind questionKind, UUID createdBy);

    void insertRubricRevision(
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
            UUID createdBy);

    void insertQuizTemplate(
            UUID templateId,
            int revisionNo,
            QuestionKind questionKind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson,
            String semanticDigest,
            UUID createdBy);

    Optional<RubricRevisionView> findRubricRevision(UUID rubricId, int revisionNo);

    Optional<QuizTemplateView> findTemplateRevision(UUID templateId, int revisionNo);

    record RubricHeader(UUID rubricId, UUID targetId, QuestionKind questionKind) {}
}
