package com.laoban.learning.application.service;

import com.laoban.learning.application.model.AudioLinkageDtos.AssociatedAudioAssetSnapshot;
import com.laoban.learning.application.model.AudioLinkageDtos.AudioLinkView;
import com.laoban.learning.application.model.AudioLinkageDtos.LinkTargetAudioCommand;
import com.laoban.learning.application.model.AudioLinkageDtos.StoredAudioLinkRow;
import com.laoban.learning.application.model.AudioLinkageDtos.TargetWordBinding;
import com.laoban.learning.application.port.in.AudioLinkageService;
import com.laoban.learning.application.port.out.AudioLinkageRepository;
import com.laoban.learning.application.port.out.MediaContentVerifier;
import com.laoban.learning.application.port.out.MediaContentVerifier.AudioVerificationResult;
import com.laoban.learning.domain.AudioLinkageDomainRules;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
import com.laoban.learning.domain.AudioLinkageDomainRules.ReadingRole;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.PinyinNormalizer;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AudioLinkageServiceImpl implements AudioLinkageService {
    private final AudioLinkageRepository repository;
    private final MediaContentVerifier mediaVerifier;

    public AudioLinkageServiceImpl(
            AudioLinkageRepository repository, MediaContentVerifier mediaVerifier) {
        this.repository = repository;
        this.mediaVerifier = mediaVerifier;
    }

    @Override
    @Transactional
    public AudioLinkView linkTargetAudio(LinkTargetAudioCommand command) {
        if (command == null
                || command.targetId() == null
                || command.readingRole() == null
                || command.notationMode() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "AUDIO_LINK_COMMAND_INVALID",
                    "targetId, readingRole, notationMode, and actorId are required");
        }
        TargetWordBinding binding =
                repository
                        .findTargetWordBinding(command.targetId(), command.targetRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_REVISION_NOT_FOUND",
                                                "Target revision not found: "
                                                        + command.targetId()
                                                        + " rev "
                                                        + command.targetRevisionNo()));

        String canonicalKey =
                PinyinNormalizer.canonicalKey(command.readingDisplay(), command.notationMode());
        String display = command.readingDisplay().trim();

        if (command.readingRole() == ReadingRole.LEXICAL) {
            String expectedTargetKey = binding.canonicalReading();
            if (!canonicalKey.equals(expectedTargetKey)) {
                throw new LearningValidationException(
                        "AUDIO_LEXICAL_READING_MISMATCH",
                        "LEXICAL audio reading "
                                + canonicalKey
                                + " does not match target canonicalReading "
                                + expectedTargetKey);
            }
        }

        UUID persistedWordId = null;
        Integer persistedWordRev = null;
        UUID persistedCharId = null;
        Integer persistedCharRev = null;
        Optional<AssociatedAudioAssetSnapshot> associatedAsset;

        if (command.readingRole() == ReadingRole.CHARACTER_REFERENCE) {
            if (command.characterId() == null || command.characterRevisionNo() == null) {
                throw new LearningValidationException(
                        "CHARACTER_REF_REQUIRED",
                        "CHARACTER_REFERENCE audio link requires characterId and characterRevisionNo");
            }
            if (!repository.existsWordCharacterLink(
                    binding.wordId(),
                    binding.wordRevisionNo(),
                    command.characterId(),
                    command.characterRevisionNo())) {
                throw new LearningValidationException(
                        "CHARACTER_NOT_IN_WORD_REVISION",
                        "Character revision is not linked to target word revision in word_character_links");
            }
            associatedAsset =
                    command.audioAssetId() == null
                            ? Optional.empty()
                            : repository.findCharacterRevisionAudioAsset(
                                    command.characterId(),
                                    command.characterRevisionNo(),
                                    command.audioAssetId());
            if (command.audioAssetId() != null && associatedAsset.isEmpty()) {
                throw new LearningValidationException(
                        "AUDIO_ASSET_WRONG_CHARACTER_REVISION",
                        "Audio asset "
                                + command.audioAssetId()
                                + " is not associated with character revision in character_revision_media");
            }
            if (associatedAsset.isPresent()) {
                persistedCharId = command.characterId();
                persistedCharRev = command.characterRevisionNo();
            }
        } else {
            if (command.characterId() != null || command.characterRevisionNo() != null) {
                throw new LearningValidationException(
                        "UNEXPECTED_CHARACTER_REF",
                        "LEXICAL/CONTEXTUAL_SURFACE audio link must not specify characterId");
            }
            associatedAsset =
                    command.audioAssetId() == null
                            ? Optional.empty()
                            : repository.findWordRevisionAudioAsset(
                                    binding.wordId(),
                                    binding.wordRevisionNo(),
                                    command.audioAssetId());
            if (command.audioAssetId() != null && associatedAsset.isEmpty()) {
                throw new LearningValidationException(
                        "AUDIO_ASSET_WRONG_WORD_REVISION",
                        "Audio asset "
                                + command.audioAssetId()
                                + " is not associated with target word revision in word_revision_media");
            }
            if (associatedAsset.isPresent()) {
                persistedWordId = binding.wordId();
                persistedWordRev = binding.wordRevisionNo();
            }
        }

        if (associatedAsset.isPresent()) {
            String assetReadingKey =
                    PinyinNormalizer.canonicalMarkedKey(associatedAsset.get().linkedReading());
            if (!canonicalKey.equals(assetReadingKey)) {
                throw new LearningValidationException(
                        "AUDIO_READING_MISMATCH",
                        "Associated media reading "
                                + assetReadingKey
                                + " does not match requested reading "
                                + canonicalKey);
            }
        }

        // Authoritative bytes verification — zero caller-supplied trust (S1-TL-01).
        AudioVerificationResult verification =
                associatedAsset
                        .map(
                                a ->
                                        mediaVerifier.verifyAudioBytes(
                                                a.assetId(),
                                                a.storageKey(),
                                                a.objectSha256(),
                                                a.sizeBytes()))
                        .orElse(new AudioVerificationResult(false, "", "AUDIO_ASSET_MISSING"));

        AudioEligibilityStatus snapshotStatus =
                AudioLinkageDomainRules.evaluateAssetEligibility(
                        associatedAsset.isPresent(),
                        verification.verified(),
                        associatedAsset.map(AssociatedAudioAssetSnapshot::status).orElse(null),
                        associatedAsset
                                .map(AssociatedAudioAssetSnapshot::reviewStatus)
                                .orElse(null),
                        associatedAsset
                                .map(AssociatedAudioAssetSnapshot::rightsStatus)
                                .orElse(null));
        String unavailableReason =
                snapshotStatus == AudioEligibilityStatus.ELIGIBLE
                        ? ""
                        : (verification.failureCode().isEmpty()
                                ? snapshotStatus.name()
                                : snapshotStatus.name() + ":" + verification.failureCode());
        UUID linkedAssetId =
                associatedAsset.map(AssociatedAudioAssetSnapshot::assetId).orElse(null);
        String linkedSha256 =
                associatedAsset.map(AssociatedAudioAssetSnapshot::objectSha256).orElse(null);

        UUID id = UUID.randomUUID();
        repository.insertAudioLink(
                id,
                command.targetId(),
                command.targetRevisionNo(),
                persistedWordId,
                persistedWordRev,
                persistedCharId,
                persistedCharRev,
                command.readingRole(),
                display,
                canonicalKey,
                linkedAssetId,
                linkedSha256,
                snapshotStatus,
                unavailableReason,
                associatedAsset.map(AssociatedAudioAssetSnapshot::status).orElse(null),
                associatedAsset.map(AssociatedAudioAssetSnapshot::reviewStatus).orElse(null),
                associatedAsset.map(AssociatedAudioAssetSnapshot::rightsStatus).orElse(null),
                verification.evidenceRef(),
                command.actorId());
        StoredAudioLinkRow stored =
                repository
                        .findRowById(id)
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "Created audio link not found: " + id));
        return toViewWithLiveEligibility(stored);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AudioLinkView> findLinks(UUID targetId, int targetRevisionNo) {
        return repository.findRows(targetId, targetRevisionNo).stream()
                .map(this::toViewWithLiveEligibility)
                .toList();
    }

    private AudioLinkView toViewWithLiveEligibility(StoredAudioLinkRow row) {
        AudioEligibilityStatus liveStatus;
        if (row.audioAssetId() == null || row.liveStorageKey() == null || row.liveSizeBytes() == null) {
            liveStatus = AudioEligibilityStatus.UNAVAILABLE_MISSING;
        } else {
            AudioVerificationResult liveCheck =
                    mediaVerifier.verifyAudioBytes(
                            row.audioAssetId(),
                            row.liveStorageKey(),
                            row.assetObjectSha256(),
                            row.liveSizeBytes());
            liveStatus =
                    AudioLinkageDomainRules.evaluateAssetEligibility(
                            true,
                            liveCheck.verified(),
                            row.liveAssetStatus(),
                            row.liveReviewStatus(),
                            row.liveRightsStatus());
        }
        return new AudioLinkView(
                row.id(),
                row.targetId(),
                row.targetRevisionNo(),
                row.wordId(),
                row.wordRevisionNo(),
                row.characterId(),
                row.characterRevisionNo(),
                row.readingRole(),
                row.readingDisplay(),
                row.canonicalReadingKey(),
                row.audioAssetId(),
                row.assetObjectSha256(),
                row.snapshotEligibilityStatus(),
                liveStatus,
                row.unavailableReason(),
                row.verificationEvidenceRef(),
                row.createdBy(),
                row.createdAt());
    }
}
