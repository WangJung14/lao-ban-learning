package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.D1AudioAttestationService;
import com.laoban.learning.application.port.out.D1AudioAttestationRepository;
import com.laoban.learning.application.port.out.D1EditorialRepository;
import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.application.port.out.LearningCandidateEvidenceRepository;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.CandidateEvidence.Duty;
import com.laoban.learning.domain.D1AudioAttestation.Candidate;
import com.laoban.learning.domain.D1AudioAttestation.Command;
import com.laoban.learning.domain.D1AudioAttestation.Decision;
import com.laoban.learning.domain.D1AudioAttestation.Receipt;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.media.application.port.in.MediaObjectIntegrityService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.UUID;

@Service
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.d1.enabled", havingValue = "true")
public class D1AudioAttestationServiceImpl implements D1AudioAttestationService {
    private final LearningAuthoringDraftRepository drafts;
    private final LearningCandidateEvidenceRepository evidence;
    private final D1EditorialRepository editorial;
    private final D1AudioAttestationRepository audio;
    private final MediaObjectIntegrityService media;
    private final TransactionTemplate tx;

    public D1AudioAttestationServiceImpl(
            LearningAuthoringDraftRepository drafts,
            LearningCandidateEvidenceRepository evidence,
            D1EditorialRepository editorial,
            D1AudioAttestationRepository audio,
            MediaObjectIntegrityService media,
            PlatformTransactionManager manager) {
        this.drafts = drafts;
        this.evidence = evidence;
        this.editorial = editorial;
        this.audio = audio;
        this.media = media;
        this.tx = new TransactionTemplate(manager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setTimeout(30);
    }

    private record Attempt(Candidate candidate, Receipt replay) {}

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Receipt decide(Actor reviewer, UUID draftId, Command command) {
        require(command != null && draftId != null, "INVALID_REQUEST", "Audio review required");
        var before = tx.execute(status -> capture(reviewer, draftId, command));
        if (before.replay() != null) return before.replay();
        var candidate = before.candidate();
        if (command.decision() == Decision.APPROVED) {
            require(
                    media.verify(candidate.format(), candidate.sha256(), candidate.sizeBytes())
                            == MediaObjectIntegrityService.Result.MATCH,
                    "INVALID_CONTENT",
                    "Physical audio bytes are missing or invalid");
        }
        return tx.execute(
                status -> {
                    var after = capture(reviewer, draftId, command);
                    if (after.replay() != null) return after.replay();
                    require(
                            candidate.equals(after.candidate()),
                            "STALE_EVIDENCE",
                            "Audio or reading changed during review");
                    var receipt =
                            audio.insert(UUID.randomUUID(), reviewer.userId(), candidate, command);
                    drafts.audit(
                            reviewer.userId(),
                            draftId,
                            "LEARNING_D1_AUDIO_REVIEW",
                            command.draftVersion(),
                            command.draftVersion(),
                            "Independent pronunciation evidence only");
                    return receipt;
                });
    }

    private Attempt capture(Actor reviewer, UUID draftId, Command command) {
        require(
                reviewer != null && drafts.lockActiveAdmin(reviewer),
                "ADMIN_REQUIRED",
                "Current admin session required");
        require(
                evidence.lockDuty(reviewer.userId(), Duty.EDITORIAL),
                "FORBIDDEN",
                "Editorial duty required");
        var initial =
                drafts.find(draftId, false)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "DRAFT_NOT_FOUND", "Draft missing"));
        require(drafts.lockCatalog(initial.dependency()), "CATALOG_PIN_STALE", "Catalog pin stale");
        var draft =
                drafts.find(draftId, true)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "DRAFT_NOT_FOUND", "Draft missing"));
        require(drafts.isD1Draft(draftId), "DRAFT_NOT_FOUND", "D1 draft missing");
        require(
                !evidence.hasEdited(reviewer.userId(), draftId)
                        && !editorial.hasAuthored(draftId, reviewer.userId()),
                "FORBIDDEN",
                "Draft authors cannot attest pronunciation");
        var prior = audio.receipt(draftId, reviewer.userId(), command.requestId());
        if (prior.isPresent()) {
            require(
                    prior.get().requestPin().equals(command.requestPin()),
                    "IDEMPOTENCY_CONFLICT",
                    "Audio review request changed");
            return new Attempt(null, prior.get());
        }
        require(
                !draft.closed() && draft.version() == command.draftVersion(),
                "STALE_DRAFT_VERSION",
                "Draft changed");
        require(
                Objects.equals(
                        audio.latest(draftId, command.reading().id(), command.associationId())
                                .orElse(null),
                        command.expectedPrevious()),
                "STALE_EVIDENCE",
                "Audio review decision changed");
        var candidate =
                audio.capture(draft, command)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "INVALID_CONTENT",
                                                "Eligible exact audio association missing"));
        require(candidate.matches(command), "STALE_EVIDENCE", "Audio review pins changed");
        return new Attempt(candidate, null);
    }
}
