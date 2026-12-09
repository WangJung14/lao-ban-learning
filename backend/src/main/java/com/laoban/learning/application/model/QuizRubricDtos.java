package com.laoban.learning.application.model;

import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.PinyinNormalizer.NotationMode;
import com.laoban.learning.domain.QuizRubricDomainRules.DistractorPolicy;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;
import com.laoban.learning.domain.QuizRubricDomainRules.StimulusContract;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class QuizRubricDtos {
    private QuizRubricDtos() {}

    public record CreateRubricCommand(
            UUID targetId,
            int targetRevisionNo,
            QuestionKind questionKind,
            NotationMode pinyinNotationMode,
            ReadingRole readingRole,
            List<String> acceptedAnswers,
            List<String> optionsBundle,
            UUID audioAssetId,
            UUID actorId) {}

    public record AddRubricRevisionCommand(
            UUID rubricId,
            UUID targetId,
            int targetRevisionNo,
            QuestionKind questionKind,
            NotationMode pinyinNotationMode,
            ReadingRole readingRole,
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
            StimulusContract stimulusContract,
            DistractorPolicy distractorPolicy,
            UUID actorId) {}

    public record TargetRevisionAssessmentSnapshot(
            UUID targetId,
            int targetRevisionNo,
            UUID wordId,
            int wordRevisionNo,
            String wordHanzi,
            String senseGlossVi,
            String canonicalReading) {}

    public record WordAudioAssetVerificationInfo(
            UUID assetId,
            String linkedReading,
            String status,
            String reviewStatus,
            String rightsStatus,
            String objectSha256,
            long sizeBytes,
            String storageKey) {}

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
