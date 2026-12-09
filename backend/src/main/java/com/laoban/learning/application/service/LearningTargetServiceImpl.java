package com.laoban.learning.application.service;

import com.laoban.learning.application.model.LearningTargetDtos.AddTargetRevisionCommand;
import com.laoban.learning.application.model.LearningTargetDtos.CatalogWordRevisionSnapshot;
import com.laoban.learning.application.model.LearningTargetDtos.CreateTargetCommand;
import com.laoban.learning.application.model.LearningTargetDtos.TargetRevisionView;
import com.laoban.learning.application.port.in.LearningTargetService;
import com.laoban.learning.application.port.out.LearningTargetRepository;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.learning.domain.PinyinNormalizer;
import com.laoban.learning.domain.TargetDomainRules;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class LearningTargetServiceImpl implements LearningTargetService {
    private final LearningTargetRepository repository;

    public LearningTargetServiceImpl(LearningTargetRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public TargetRevisionView createTarget(CreateTargetCommand command) {
        if (command == null || command.wordId() == null || command.actorId() == null) {
            throw new LearningValidationException(
                    "TARGET_COMMAND_INVALID", "wordId and actorId are required");
        }
        String targetCode = TargetDomainRules.validateTargetCode(command.targetCode());
        String gloss = TargetDomainRules.validateSenseGlossVi(command.senseGlossVi());
        String canonicalReading = PinyinNormalizer.canonicalMarkedKey(command.reading());
        String provenance = TargetDomainRules.validateProvenanceRef(command.provenanceRef());
        String contextNote = command.contextNote() == null ? "" : command.contextNote().trim();

        CatalogWordRevisionSnapshot catalogRev =
                repository
                        .findCatalogWordRevision(command.wordId(), command.wordRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "CATALOG_WORD_REVISION_NOT_FOUND",
                                                "Catalog word revision does not exist: "
                                                        + command.wordId()
                                                        + " rev "
                                                        + command.wordRevisionNo()));
        if (command.primary() && repository.existsPrimaryTargetForWord(catalogRev.wordId())) {
            throw new LearningValidationException(
                    "DUPLICATE_PRIMARY_TARGET",
                    "Word already has a primary target binding: " + catalogRev.wordId());
        }
        if (repository.existsTargetCodeForWord(catalogRev.wordId(), targetCode)) {
            throw new LearningValidationException(
                    "DUPLICATE_TARGET_CODE",
                    "Duplicate targetCode for word: " + targetCode);
        }

        UUID targetId = UUID.randomUUID();
        String digest =
                TargetDomainRules.computeTargetRevisionDigest(
                        targetId,
                        catalogRev.wordId(),
                        catalogRev.revisionNo(),
                        gloss,
                        canonicalReading,
                        contextNote,
                        provenance);
        repository.insertTarget(
                targetId, catalogRev.wordId(), targetCode, command.primary(), command.actorId());
        repository.insertTargetRevision(
                targetId,
                1,
                catalogRev.wordId(),
                catalogRev.revisionNo(),
                gloss,
                canonicalReading,
                contextNote,
                provenance,
                digest,
                command.actorId());
        return repository
                .findRevision(targetId, 1)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created target revision not found: " + targetId));
    }

    @Override
    @Transactional
    public TargetRevisionView addRevision(AddTargetRevisionCommand command) {
        if (command == null
                || command.targetId() == null
                || command.wordId() == null
                || command.actorId() == null) {
            throw new LearningValidationException(
                    "TARGET_REVISION_COMMAND_INVALID",
                    "targetId, wordId, and actorId are required");
        }
        UUID existingWordId =
                repository
                        .findTargetWordId(command.targetId())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "TARGET_NOT_FOUND",
                                                "Target not found: " + command.targetId()));
        if (!existingWordId.equals(command.wordId())) {
            throw new LearningValidationException(
                    "TARGET_WORD_IDENTITY_MISMATCH",
                    "Target is immutably bound to word "
                            + existingWordId
                            + ", cannot rebind to "
                            + command.wordId());
        }
        CatalogWordRevisionSnapshot catalogRev =
                repository
                        .findCatalogWordRevision(command.wordId(), command.wordRevisionNo())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "CATALOG_WORD_REVISION_NOT_FOUND",
                                                "Catalog word revision does not exist: "
                                                        + command.wordId()
                                                        + " rev "
                                                        + command.wordRevisionNo()));
        String gloss = TargetDomainRules.validateSenseGlossVi(command.senseGlossVi());
        String canonicalReading = PinyinNormalizer.canonicalMarkedKey(command.reading());
        String provenance = TargetDomainRules.validateProvenanceRef(command.provenanceRef());
        String contextNote = command.contextNote() == null ? "" : command.contextNote().trim();

        int nextRev = repository.nextTargetRevisionNo(command.targetId());
        String digest =
                TargetDomainRules.computeTargetRevisionDigest(
                        command.targetId(),
                        catalogRev.wordId(),
                        catalogRev.revisionNo(),
                        gloss,
                        canonicalReading,
                        contextNote,
                        provenance);
        repository.insertTargetRevision(
                command.targetId(),
                nextRev,
                catalogRev.wordId(),
                catalogRev.revisionNo(),
                gloss,
                canonicalReading,
                contextNote,
                provenance,
                digest,
                command.actorId());
        return repository
                .findRevision(command.targetId(), nextRev)
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Created target revision not found: "
                                                + command.targetId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TargetRevisionView> findRevision(UUID targetId, int revisionNo) {
        return repository.findRevision(targetId, revisionNo);
    }
}
