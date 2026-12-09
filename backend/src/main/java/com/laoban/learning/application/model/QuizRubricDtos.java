package com.laoban.learning.application.model;

import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class QuizRubricDtos {
    private QuizRubricDtos() {}

    public record CreateRubricCommand(
            UUID targetId,
            int targetRevisionNo,
            QuestionKind questionKind,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId,
            UUID actorId) {}

    public record AddRubricRevisionCommand(
            UUID rubricId,
            UUID targetId,
            int targetRevisionNo,
            QuestionKind questionKind,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId,
            UUID actorId) {}

    public record CreateQuizTemplateCommand(
            UUID templateId,
            QuestionKind questionKind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson,
            UUID actorId) {}

    public record RubricRevisionView(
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
            UUID createdBy,
            Instant createdAt) {}

    public record QuizTemplateView(
            UUID templateId,
            int revisionNo,
            String mode,
            QuestionKind questionKind,
            String generatorVersion,
            UUID rubricId,
            int rubricRevisionNo,
            String stimulusContractJson,
            String distractorPolicyJson,
            String semanticDigest,
            UUID createdBy,
            Instant createdAt) {}
}
