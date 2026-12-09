package com.laoban.learning.application.service;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterOccurrenceView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterRevisionSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.OccurrenceInput;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.RecordWordOccurrencesCommand;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.StrokeAssetSnapshot;
import com.laoban.learning.application.port.in.CharacterOccurrenceService;
import com.laoban.learning.application.port.out.CharacterOccurrenceRepository;
import com.laoban.learning.domain.CharacterStrokeDomainRules;
import com.laoban.learning.domain.CharacterStrokeDomainRules.HanPosition;
import com.laoban.learning.domain.CharacterStrokeDomainRules.StrokeEligibilityStatus;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CharacterOccurrenceServiceImpl implements CharacterOccurrenceService {
    private final CharacterOccurrenceRepository repository;

    public CharacterOccurrenceServiceImpl(CharacterOccurrenceRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public List<CharacterOccurrenceView> recordWordOccurrences(
            RecordWordOccurrencesCommand command) {
        if (command == null
                || command.wordId() == null
                || command.actorId() == null
                || command.occurrences() == null) {
            throw new LearningValidationException(
                    "OCCURRENCE_COMMAND_INVALID",
                    "wordId, occurrences, and actorId are required");
        }
        String wordHanzi =
                repository
                        .findWordRevisionHanzi(command.wordId(), command.wordRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "WORD_REVISION_NOT_FOUND",
                                                "Catalog word revision not found: "
                                                        + command.wordId()
                                                        + " rev "
                                                        + command.wordRevisionNo()));
        List<HanPosition> expectedPositions =
                CharacterStrokeDomainRules.extractHanPositions(wordHanzi);
        Map<Integer, OccurrenceInput> byPosition = new HashMap<>();
        for (OccurrenceInput input : command.occurrences()) {
            if (byPosition.put(input.codepointPosition(), input) != null) {
                throw new LearningValidationException(
                        "DUPLICATE_OCCURRENCE_POSITION",
                        "Duplicate codepoint position: " + input.codepointPosition());
            }
        }
        if (byPosition.size() != expectedPositions.size()) {
            throw new LearningValidationException(
                    "OCCURRENCE_POSITION_COVERAGE_MISMATCH",
                    "Occurrence count "
                            + byPosition.size()
                            + " does not match Han codepoints "
                            + expectedPositions.size());
        }

        for (HanPosition expected : expectedPositions) {
            OccurrenceInput input = byPosition.get(expected.codepointPosition());
            if (input == null) {
                throw new LearningValidationException(
                        "MISSING_HAN_POSITION",
                        "Missing Han occurrence at codepoint position "
                                + expected.codepointPosition());
            }
            CharacterRevisionSnapshot charRev =
                    repository
                            .findCharacterRevision(input.characterId(), input.characterRevisionNo())
                            .orElseThrow(
                                    () ->
                                            new LearningValidationException(
                                                    "CHARACTER_REVISION_NOT_FOUND",
                                                    "Character revision not found: "
                                                            + input.characterId()
                                                            + " rev "
                                                            + input.characterRevisionNo()));
            if (!expected.character().equals(charRev.hanzi())) {
                throw new LearningValidationException(
                        "CHARACTER_HANZI_MISMATCH",
                        "Position "
                                + expected.codepointPosition()
                                + " expects '"
                                + expected.character()
                                + "' but character revision has '"
                                + charRev.hanzi()
                                + "'");
            }

            Optional<StrokeAssetSnapshot> assetOpt =
                    input.strokeAssetId() == null
                            ? Optional.empty()
                            : repository.findStrokeAsset(input.strokeAssetId());
            boolean assetLinked =
                    assetOpt.isPresent() && "STROKE_DATA".equals(assetOpt.get().mediaType());
            StrokeEligibilityStatus status =
                    CharacterStrokeDomainRules.evaluateStrokeEligibility(
                            assetLinked,
                            input.strokePayloadValid(),
                            input.payloadStrokeCount(),
                            charRev.strokeCount(),
                            assetOpt.map(StrokeAssetSnapshot::status).orElse(null),
                            assetOpt.map(StrokeAssetSnapshot::reviewStatus).orElse(null),
                            assetOpt.map(StrokeAssetSnapshot::rightsStatus).orElse(null));
            String blockingReason =
                    status == StrokeEligibilityStatus.ELIGIBLE ? "" : status.name();
            UUID verifiedAssetId = assetLinked ? assetOpt.get().assetId() : null;

            repository.insertOccurrence(
                    command.wordId(),
                    command.wordRevisionNo(),
                    expected.codepointPosition(),
                    charRev.characterId(),
                    charRev.revisionNo(),
                    verifiedAssetId,
                    charRev.strokeCount(),
                    status,
                    blockingReason,
                    command.actorId());
        }
        return repository.findOccurrences(command.wordId(), command.wordRevisionNo());
    }

    @Override
    @Transactional(readOnly = true)
    public List<CharacterOccurrenceView> findOccurrences(UUID wordId, int wordRevisionNo) {
        return repository.findOccurrences(wordId, wordRevisionNo);
    }
}
