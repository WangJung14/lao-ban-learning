package com.laoban.learning.application.service;

import com.laoban.learning.application.model.QuizRubricDtos.AddRubricRevisionCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateQuizTemplateCommand;
import com.laoban.learning.application.model.QuizRubricDtos.CreateRubricCommand;
import com.laoban.learning.application.model.QuizRubricDtos.QuizTemplateView;
import com.laoban.learning.application.model.QuizRubricDtos.RubricRevisionView;
import com.laoban.learning.application.model.QuizRubricDtos.TargetRevisionAssessmentSnapshot;
import com.laoban.learning.application.model.QuizRubricDtos.WordAudioAssetVerificationInfo;
import com.laoban.learning.application.port.in.QuizRubricService;
import com.laoban.learning.application.port.out.MediaContentVerifier;
import com.laoban.learning.application.port.out.MediaContentVerifier.AudioVerificationResult;
import com.laoban.learning.application.port.out.QuizRubricRepository;
import com.laoban.learning.application.port.out.QuizRubricRepository.RubricHeader;
import com.laoban.learning.domain.AudioLinkageDomainRules;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.PinyinNormalizer;
import com.laoban.learning.domain.QuizRubricDomainRules;
import com.laoban.learning.domain.QuizRubricDomainRules.QuestionKind;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class QuizRubricServiceImpl implements QuizRubricService {
    private final QuizRubricRepository repository;
    private final MediaContentVerifier mediaVerifier;

    public QuizRubricServiceImpl(
            QuizRubricRepository repository, MediaContentVerifier mediaVerifier) {
        this.repository = repository;
        this.mediaVerifier = mediaVerifier;
    }

    @Override
    @Transactional
    public RubricRevisionView createRubric(CreateRubricCommand command) {
        if (command == null || command.targetId() == null || command.actorId() == null) {
            throw new LearningValidationException(
                    "RUBRIC_COMMAND_INVALID", "targetId and actorId are required");
        }
        TargetRevisionAssessmentSnapshot target =
                requireTargetAndAudio(
                        command.targetId(),
                        command.targetRevisionNo(),
                        command.questionKind(),
                        command.audioAssetId());
        QuizRubricDomainRules.validateRubricPayload(
                command.questionKind(),
                target.wordHanzi(),
                target.senseGlossVi(),
                target.canonicalReading(),
                command.pinyinNotationMode(),
                command.readingRole(),
                command.acceptedAnswers(),
                command.optionsBundle(),
                command.audioAssetId());

        UUID rubricId = UUID.randomUUID();
        String digest =
                QuizRubricDomainRules.computeRubricSemanticDigest(
                        rubricId,
                        command.targetId(),
                        command.targetRevisionNo(),
                        command.questionKind(),
                        command.pinyinNotationMode(),
                        command.acceptedAnswers(),
                        command.optionsBundle(),
                        command.audioAssetId());
        UUID audioWordId =
                command.questionKind() == QuestionKind.AUDIO_TO_HANZI ? target.wordId() : null;
        Integer audioWordRev =
                command.questionKind() == QuestionKind.AUDIO_TO_HANZI
                        ? target.wordRevisionNo()
                        : null;
        repository.insertRubric(
                rubricId, command.targetId(), command.questionKind(), command.actorId());
        repository.insertRubricRevision(
                rubricId,
                1,
                command.targetId(),
                command.targetRevisionNo(),
                audioWordId,
                audioWordRev,
                command.questionKind(),
                PinyinNormalizer.VERSION,
                command.acceptedAnswers(),
                command.optionsBundle(),
                command.audioAssetId(),
                digest,
                command.actorId());
        return repository
                .findRubricRevision(rubricId, 1)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created rubric revision not found: " + rubricId));
    }

    @Override
    @Transactional
    public RubricRevisionView addRubricRevision(AddRubricRevisionCommand command) {
        if (command == null
                || command.rubricId() == null
                || command.targetId() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "RUBRIC_REVISION_COMMAND_INVALID",
                    "rubricId, targetId, and actorId are required");
        }
        RubricHeader header =
                repository
                        .findRubricHeader(command.rubricId())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "RUBRIC_NOT_FOUND",
                                                "Rubric not found: " + command.rubricId()));
        if (!header.targetId().equals(command.targetId())
                || header.questionKind() != command.questionKind()) {
            throw new LearningValidationException(
                    "RUBRIC_IDENTITY_MISMATCH",
                    "Rubric revision must preserve exact targetId and questionKind");
        }
        TargetRevisionAssessmentSnapshot target =
                requireTargetAndAudio(
                        command.targetId(),
                        command.targetRevisionNo(),
                        command.questionKind(),
                        command.audioAssetId());
        QuizRubricDomainRules.validateRubricPayload(
                command.questionKind(),
                target.wordHanzi(),
                target.senseGlossVi(),
                target.canonicalReading(),
                command.pinyinNotationMode(),
                command.readingRole(),
                command.acceptedAnswers(),
                command.optionsBundle(),
                command.audioAssetId());

        int nextRev = repository.nextRubricRevisionNo(command.rubricId());
        String digest =
                QuizRubricDomainRules.computeRubricSemanticDigest(
                        command.rubricId(),
                        command.targetId(),
                        command.targetRevisionNo(),
                        command.questionKind(),
                        command.pinyinNotationMode(),
                        command.acceptedAnswers(),
                        command.optionsBundle(),
                        command.audioAssetId());
        UUID audioWordId =
                command.questionKind() == QuestionKind.AUDIO_TO_HANZI ? target.wordId() : null;
        Integer audioWordRev =
                command.questionKind() == QuestionKind.AUDIO_TO_HANZI
                        ? target.wordRevisionNo()
                        : null;
        repository.insertRubricRevision(
                command.rubricId(),
                nextRev,
                command.targetId(),
                command.targetRevisionNo(),
                audioWordId,
                audioWordRev,
                command.questionKind(),
                PinyinNormalizer.VERSION,
                command.acceptedAnswers(),
                command.optionsBundle(),
                command.audioAssetId(),
                digest,
                command.actorId());
        return repository
                .findRubricRevision(command.rubricId(), nextRev)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created rubric revision not found: "
                                                + command.rubricId()));
    }

    @Override
    @Transactional
    public QuizTemplateView createTemplateRevision(CreateQuizTemplateCommand command) {
        if (command == null
                || command.rubricId() == null
                || command.questionKind() == null
                || command.actorId() == null
                || command.generatorVersion() == null
                || command.generatorVersion().isBlank()) {
            throw new LearningValidationException(
                    "TEMPLATE_COMMAND_INVALID",
                    "questionKind, generatorVersion, rubricId, and actorId are required");
        }
        QuizRubricDomainRules.validateSafeText(command.generatorVersion(), "generatorVersion", 32);
        RubricRevisionView rubricRev =
                repository
                        .findRubricRevision(command.rubricId(), command.rubricRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "RUBRIC_REVISION_NOT_FOUND",
                                                "Rubric revision not found: "
                                                        + command.rubricId()
                                                        + " rev "
                                                        + command.rubricRevisionNo()));
        if (rubricRev.questionKind() != command.questionKind()) {
            throw new LearningValidationException(
                    "TEMPLATE_KIND_MISMATCH",
                    "Template questionKind "
                            + command.questionKind()
                            + " does not match pinned rubric kind "
                            + rubricRev.questionKind());
        }
        TargetRevisionAssessmentSnapshot target =
                repository
                        .findTargetAssessmentSnapshot(
                                rubricRev.targetId(), rubricRev.targetRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_REVISION_NOT_FOUND",
                                                "Pinned rubric target revision missing"));
        QuizRubricDomainRules.validateTemplateContracts(
                command.questionKind(),
                target.wordHanzi(),
                target.canonicalReading(),
                command.stimulusContract(),
                command.distractorPolicy());

        String stimulusJson =
                QuizRubricDomainRules.toCanonicalStimulusJson(command.stimulusContract());
        String distractorJson =
                QuizRubricDomainRules.toCanonicalDistractorPolicyJson(command.distractorPolicy());

        UUID templateId =
                command.templateId() == null ? UUID.randomUUID() : command.templateId();
        int nextRev = repository.nextTemplateRevisionNo(templateId);
        String digest =
                QuizRubricDomainRules.computeTemplateDigest(
                        templateId,
                        command.questionKind(),
                        command.generatorVersion().trim(),
                        rubricRev.rubricId(),
                        rubricRev.revisionNo(),
                        stimulusJson,
                        distractorJson);
        repository.insertQuizTemplate(
                templateId,
                nextRev,
                command.questionKind(),
                command.generatorVersion().trim(),
                rubricRev.rubricId(),
                rubricRev.revisionNo(),
                stimulusJson,
                distractorJson,
                digest,
                command.actorId());
        return repository
                .findTemplateRevision(templateId, nextRev)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created quiz template not found: " + templateId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RubricRevisionView> findRubricRevision(UUID rubricId, int revisionNo) {
        return repository.findRubricRevision(rubricId, revisionNo);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<QuizTemplateView> findTemplateRevision(UUID templateId, int revisionNo) {
        return repository.findTemplateRevision(templateId, revisionNo);
    }

    private TargetRevisionAssessmentSnapshot requireTargetAndAudio(
            UUID targetId, int targetRevisionNo, QuestionKind kind, UUID audioAssetId) {
        TargetRevisionAssessmentSnapshot target =
                repository
                        .findTargetAssessmentSnapshot(targetId, targetRevisionNo)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_REVISION_NOT_FOUND",
                                                "Target revision not found: "
                                                        + targetId
                                                        + " rev "
                                                        + targetRevisionNo));
        if (kind == QuestionKind.AUDIO_TO_HANZI) {
            if (audioAssetId == null) {
                throw new LearningValidationException(
                        "QUIZ_AUDIO_REQUIRED",
                        "AUDIO_TO_HANZI rubric requires an exact pinned audioAssetId");
            }
            WordAudioAssetVerificationInfo asset =
                    repository
                            .findWordRevisionAudioAsset(
                                    target.wordId(), target.wordRevisionNo(), audioAssetId)
                            .orElseThrow(
                                    () ->
                                            new LearningValidationException(
                                                    "AUDIO_ASSET_WRONG_WORD_REVISION",
                                                    "AUDIO_TO_HANZI asset is not associated with target word revision in word_revision_media: "
                                                            + audioAssetId));
            AudioVerificationResult bytesCheck =
                    mediaVerifier.verifyAudioBytes(
                            asset.assetId(),
                            asset.storageKey(),
                            asset.objectSha256(),
                            asset.sizeBytes());
            AudioEligibilityStatus status =
                    AudioLinkageDomainRules.evaluateAssetEligibility(
                            true,
                            bytesCheck.verified(),
                            asset.status(),
                            asset.reviewStatus(),
                            asset.rightsStatus());
            if (status != AudioEligibilityStatus.ELIGIBLE) {
                throw new LearningValidationException(
                        "AUDIO_ASSET_INELIGIBLE",
                        "Pinned AUDIO_TO_HANZI asset failed eligibility/integrity check: "
                                + status
                                + (bytesCheck.failureCode().isEmpty()
                                        ? ""
                                        : ":" + bytesCheck.failureCode()));
            }
        }
        return target;
    }
}
