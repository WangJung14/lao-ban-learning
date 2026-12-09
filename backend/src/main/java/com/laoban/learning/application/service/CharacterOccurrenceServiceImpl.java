package com.laoban.learning.application.service;

import com.laoban.learning.application.model.CharacterOccurrenceDtos.AssociatedStrokeAssetSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterOccurrenceView;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.CharacterRevisionSnapshot;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.OccurrenceInput;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.RecordWordOccurrencesCommand;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.StoredOccurrenceRow;
import com.laoban.learning.application.model.CharacterOccurrenceDtos.WordCharacterLinkSnapshot;
import com.laoban.learning.application.port.in.CharacterOccurrenceService;
import com.laoban.learning.application.port.out.CharacterOccurrenceRepository;
import com.laoban.learning.application.port.out.MediaContentVerifier;
import com.laoban.learning.application.port.out.MediaContentVerifier.StrokeVerificationResult;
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
    private final MediaContentVerifier mediaVerifier;

    public CharacterOccurrenceServiceImpl(
            CharacterOccurrenceRepository repository, MediaContentVerifier mediaVerifier) {
        this.repository = repository;
        this.mediaVerifier = mediaVerifier;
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

        // S1-TL-01: Reconcile against authoritative word_character_links for exact revision.
        Map<Integer, WordCharacterLinkSnapshot> authoritativeLinks = new HashMap<>();
        for (WordCharacterLinkSnapshot link :
                repository.findWordCharacterLinks(command.wordId(), command.wordRevisionNo())) {
            authoritativeLinks.put(link.position(), link);
        }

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
            WordCharacterLinkSnapshot authLink =
                    authoritativeLinks.get(expected.codepointPosition());
            if (authLink == null
                    || !authLink.characterId().equals(input.characterId())
                    || authLink.characterRevisionNo() != input.characterRevisionNo()) {
                throw new LearningValidationException(
                        "WORD_CHARACTER_LINK_MISMATCH",
                        "Occurrence at position "
                                + expected.codepointPosition()
                                + " does not match authoritative word_character_links");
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

            Optional<AssociatedStrokeAssetSnapshot> assetOpt =
                    input.strokeAssetId() == null
                            ? Optional.empty()
                            : repository.findCharacterRevisionStrokeAsset(
                                    charRev.characterId(),
                                    charRev.revisionNo(),
                                    input.strokeAssetId());
            if (input.strokeAssetId() != null && assetOpt.isEmpty()) {
                throw new LearningValidationException(
                        "STROKE_ASSET_WRONG_CHARACTER_REVISION",
                        "Stroke asset "
                                + input.strokeAssetId()
                                + " is not associated with character revision in character_revision_media");
            }

            // Authoritative stroke payload & count verification (zero caller trust).
            StrokeVerificationResult verification =
                    assetOpt
                            .map(
                                    a ->
                                            mediaVerifier.verifyStrokePayload(
                                                    a.assetId(),
                                                    a.storageKey(),
                                                    a.objectSha256(),
                                                    a.sizeBytes()))
                            .orElse(
                                    new StrokeVerificationResult(
                                            false, null, "", "STROKE_ASSET_MISSING"));

            StrokeEligibilityStatus snapshotStatus =
                    CharacterStrokeDomainRules.evaluateStrokeEligibility(
                            assetOpt.isPresent(),
                            verification.verified(),
                            verification.parsedStrokeCount(),
                            charRev.strokeCount(),
                            assetOpt.map(AssociatedStrokeAssetSnapshot::status).orElse(null),
                            assetOpt.map(AssociatedStrokeAssetSnapshot::reviewStatus).orElse(null),
                            assetOpt.map(AssociatedStrokeAssetSnapshot::rightsStatus).orElse(null));
            String blockingReason =
                    snapshotStatus == StrokeEligibilityStatus.ELIGIBLE
                            ? ""
                            : (verification.failureCode().isEmpty()
                                    ? snapshotStatus.name()
                                    : snapshotStatus.name() + ":" + verification.failureCode());
            UUID verifiedAssetId =
                    assetOpt.map(AssociatedStrokeAssetSnapshot::assetId).orElse(null);

            repository.insertOccurrence(
                    command.wordId(),
                    command.wordRevisionNo(),
                    expected.codepointPosition(),
                    charRev.characterId(),
                    charRev.revisionNo(),
                    verifiedAssetId,
                    charRev.strokeCount(),
                    snapshotStatus,
                    blockingReason,
                    assetOpt.map(AssociatedStrokeAssetSnapshot::status).orElse(null),
                    assetOpt.map(AssociatedStrokeAssetSnapshot::reviewStatus).orElse(null),
                    assetOpt.map(AssociatedStrokeAssetSnapshot::rightsStatus).orElse(null),
                    verification.evidenceRef(),
                    command.actorId());
        }
        return findOccurrences(command.wordId(), command.wordRevisionNo());
    }

    @Override
    @Transactional(readOnly = true)
    public List<CharacterOccurrenceView> findOccurrences(UUID wordId, int wordRevisionNo) {
        return repository.findOccurrenceRows(wordId, wordRevisionNo).stream()
                .map(this::toViewWithLiveEligibility)
                .toList();
    }

    private CharacterOccurrenceView toViewWithLiveEligibility(StoredOccurrenceRow row) {
        StrokeEligibilityStatus liveStatus;
        if (row.strokeAssetId() == null
                || row.liveStorageKey() == null
                || row.liveSha256() == null
                || row.liveSizeBytes() == null) {
            liveStatus = StrokeEligibilityStatus.BLOCKED_MISSING_STROKE;
        } else {
            StrokeVerificationResult liveCheck =
                    mediaVerifier.verifyStrokePayload(
                            row.strokeAssetId(),
                            row.liveStorageKey(),
                            row.liveSha256(),
                            row.liveSizeBytes());
            liveStatus =
                    CharacterStrokeDomainRules.evaluateStrokeEligibility(
                            true,
                            liveCheck.verified(),
                            liveCheck.parsedStrokeCount(),
                            row.declaredStrokeCount(),
                            row.liveAssetStatus(),
                            row.liveReviewStatus(),
                            row.liveRightsStatus());
        }
        return new CharacterOccurrenceView(
                row.wordId(),
                row.wordRevisionNo(),
                row.codepointPosition(),
                row.characterId(),
                row.characterRevisionNo(),
                row.strokeAssetId(),
                row.declaredStrokeCount(),
                row.snapshotEligibilityStatus(),
                liveStatus,
                row.blockingReason(),
                row.verificationEvidenceRef(),
                row.createdBy(),
                row.createdAt());
    }
}
