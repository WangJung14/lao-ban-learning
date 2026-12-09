package com.laoban.learning.application.service;

import com.laoban.learning.application.model.AudioLinkageDtos.AudioAssetSnapshot;
import com.laoban.learning.application.model.AudioLinkageDtos.AudioLinkView;
import com.laoban.learning.application.model.AudioLinkageDtos.LinkTargetAudioCommand;
import com.laoban.learning.application.port.in.AudioLinkageService;
import com.laoban.learning.application.port.out.AudioLinkageRepository;
import com.laoban.learning.domain.AudioLinkageDomainRules;
import com.laoban.learning.domain.AudioLinkageDomainRules.AudioEligibilityStatus;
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

    public AudioLinkageServiceImpl(AudioLinkageRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public AudioLinkView linkTargetAudio(LinkTargetAudioCommand command) {
        if (command == null
                || command.targetId() == null
                || command.readingRole() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "AUDIO_LINK_COMMAND_INVALID",
                    "targetId, readingRole, and actorId are required");
        }
        if (!repository.existsTargetRevision(command.targetId(), command.targetRevisionNo())) {
            throw new LearningValidationException(
                    "TARGET_REVISION_NOT_FOUND",
                    "Target revision not found: "
                            + command.targetId()
                            + " rev "
                            + command.targetRevisionNo());
        }
        String canonicalKey = PinyinNormalizer.canonicalKey(command.readingDisplay());
        String display = command.readingDisplay().trim();

        // Evaluate exact assetId independently (never fall back to same-hash asset or TTS).
        Optional<AudioAssetSnapshot> assetOpt =
                command.audioAssetId() == null
                        ? Optional.empty()
                        : repository.findAudioAssetById(command.audioAssetId());
        boolean assetPresent =
                assetOpt.isPresent() && "AUDIO".equals(assetOpt.get().mediaType());
        AudioEligibilityStatus status =
                AudioLinkageDomainRules.evaluateAssetEligibility(
                        assetPresent,
                        command.bytesIntegrityVerified(),
                        assetOpt.map(AudioAssetSnapshot::status).orElse(null),
                        assetOpt.map(AudioAssetSnapshot::reviewStatus).orElse(null),
                        assetOpt.map(AudioAssetSnapshot::rightsStatus).orElse(null));
        String unavailableReason =
                status == AudioEligibilityStatus.ELIGIBLE ? "" : status.name();
        UUID linkedAssetId = assetPresent ? assetOpt.get().assetId() : null;
        String linkedSha256 = assetPresent ? assetOpt.get().objectSha256() : null;

        UUID id = UUID.randomUUID();
        repository.insertAudioLink(
                id,
                command.targetId(),
                command.targetRevisionNo(),
                command.readingRole(),
                display,
                canonicalKey,
                linkedAssetId,
                linkedSha256,
                status,
                unavailableReason,
                command.actorId());
        return repository
                .findById(id)
                .orElseThrow(
                        () -> new IllegalStateException("Created audio link not found: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AudioLinkView> findLinks(UUID targetId, int targetRevisionNo) {
        return repository.findLinks(targetId, targetRevisionNo);
    }
}
