package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.LearningAuthoringDraftService;
import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Apply;
import com.laoban.learning.domain.AuthoringDraft.Change;
import com.laoban.learning.domain.AuthoringDraft.Create;
import com.laoban.learning.domain.AuthoringDraft.Diagnostic;
import com.laoban.learning.domain.AuthoringDraft.Mutation;
import com.laoban.learning.domain.AuthoringDraft.Operation;
import com.laoban.learning.domain.AuthoringDraft.Receipt;
import com.laoban.learning.domain.AuthoringDraft.Ref;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.AuthoringDraft.WordBinding;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.candidate.enabled", havingValue = "true")
@Transactional(isolation = Isolation.READ_COMMITTED)
public class LearningAuthoringDraftServiceImpl implements LearningAuthoringDraftService {
    private final LearningAuthoringDraftRepository repository;

    public LearningAuthoringDraftServiceImpl(LearningAuthoringDraftRepository repository) {
        this.repository = repository;
    }

    @Override
    public Mutation create(Actor actor, Create command) {
        authorize(actor);
        require(command != null, "INVALID_CREATE", "Create command is required");
        require(
                repository.lockCatalog(command.dependency()),
                "CATALOG_PIN_STALE",
                "Managed active catalog seal is not current");
        String digest = command.requestDigest();
        UUID resource = command.dependency().levelId();
        var prior = repository.receipt(actor.userId(), "CREATE", resource, command.requestId());
        if (prior.isPresent()) return replay(prior.get(), digest);
        require(
                !repository.openDraftExists(resource),
                "OPEN_DRAFT_EXISTS",
                "Only one open draft per level is allowed");
        UUID draftId = UUID.randomUUID();
        repository.insertDraft(draftId, UUID.randomUUID(), actor.userId(), command);
        repository.record(
                actor.userId(),
                "CREATE",
                resource,
                command.requestId(),
                new Receipt(draftId, 1, digest));
        repository.audit(
                actor.userId(), draftId, "LEARNING_DRAFT_CREATE", null, 1, command.reason());
        return new Mutation(draftId, 1, false);
    }

    @Override
    public Mutation apply(Actor actor, Apply command) {
        require(command != null, "INVALID_APPLY", "Apply command is required");
        Snapshot draft = lock(actor, command.draftId());
        String digest = command.requestDigest();
        var prior = repository.receipt(actor.userId(), "APPLY", draft.id(), command.requestId());
        if (prior.isPresent()) return replay(prior.get(), digest);
        require(!draft.closed(), "DRAFT_CLOSED", "Draft is closed");
        require(
                draft.version() == command.expectedVersion(),
                "STALE_DRAFT_VERSION",
                "Draft changed since it was read");
        for (Change change : command.changes()) {
            Optional<Ref> current = repository.boundCard(draft.id(), change.wordId());
            require(
                    Objects.equals(current.orElse(null), change.expectedCard()),
                    "STALE_WORD_BINDING",
                    "Expected exact word/card binding does not match");
            if (change.operation() != Operation.ADD) {
                repository.removeWord(draft.id(), change.wordId());
            }
            if (change.operation() != Operation.REMOVE) {
                require(
                        repository.insertWord(
                                draft.id(),
                                draft.dependency().releaseId(),
                                change.wordId(),
                                change.selection().card()),
                        "INVALID_CARD_PIN",
                        "Card must belong to an exact catalog member");
                for (var quiz : change.selection().quizzes()) {
                    require(
                            repository.insertQuiz(draft.id(), change.wordId(), quiz),
                            "INVALID_TEMPLATE_PIN",
                            "Template must match exact target revision and kind");
                }
            }
        }
        require(
                repository.advance(draft.id(), command.expectedVersion()),
                "STALE_DRAFT_VERSION",
                "CAS failed");
        long result = command.expectedVersion() + 1;
        repository.record(
                actor.userId(),
                "APPLY",
                draft.id(),
                command.requestId(),
                new Receipt(draft.id(), result, digest));
        repository.audit(
                actor.userId(),
                draft.id(),
                "LEARNING_DRAFT_APPLY",
                draft.version(),
                result,
                "Internal candidate atomic definition selection");
        return new Mutation(draft.id(), result, false);
    }

    @Override
    public Snapshot get(Actor actor, UUID draftId) {
        return lock(actor, draftId);
    }

    @Override
    public List<WordBinding> list(
            Actor actor, UUID draftId, long expectedVersion, UUID afterWord, int limit) {
        require(limit >= 1 && limit <= 100, "INVALID_PAGE", "Page limit must be between 1 and 100");
        Snapshot draft = lock(actor, draftId);
        require(
                draft.version() == expectedVersion,
                "STALE_DRAFT_VERSION",
                "Read a fresh draft page");
        return List.copyOf(repository.list(draft.id(), afterWord, limit));
    }

    @Override
    public Diagnostic diagnose(Actor actor, UUID draftId, long expectedVersion) {
        Snapshot draft = lock(actor, draftId);
        require(draft.version() == expectedVersion, "STALE_DRAFT_VERSION", "Read a fresh draft");
        return new Diagnostic(
                draft.id(),
                draft.version(),
                repository.coverage(draft.id(), draft.dependency().releaseId()));
    }

    private void authorize(Actor actor) {
        require(
                actor != null && repository.lockActiveAdmin(actor),
                "ADMIN_REQUIRED",
                "Current active admin and live access session required");
    }

    private Snapshot lock(Actor actor, UUID id) {
        authorize(actor);
        require(id != null, "DRAFT_REQUIRED", "Draft ID required");
        Snapshot initial =
                repository
                        .find(id, false)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "DRAFT_NOT_FOUND", "Draft not found"));
        require(
                repository.lockCatalog(initial.dependency()),
                "CATALOG_PIN_STALE",
                "Managed active catalog seal is not current");
        Snapshot locked =
                repository
                        .find(id, true)
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "DRAFT_NOT_FOUND", "Draft not found"));
        require(
                locked.dependency().equals(initial.dependency()),
                "CATALOG_PIN_STALE",
                "Draft dependency changed");
        require(!repository.isD1Draft(id), "DRAFT_NOT_FOUND", "Legacy authoring draft not found");
        return locked;
    }

    private Mutation replay(Receipt receipt, String digest) {
        require(
                receipt.payloadDigest().equals(digest),
                "IDEMPOTENCY_CONFLICT",
                "Request ID already used for a different payload");
        return new Mutation(receipt.draftId(), receipt.version(), true);
    }
}
