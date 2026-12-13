package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.D1AuthoringService;
import com.laoban.learning.application.port.out.D1AuthoringCodec;
import com.laoban.learning.application.port.out.D1AuthoringRepository;
import com.laoban.learning.application.port.out.D1EditorialCodec;
import com.laoban.learning.application.port.out.D1EditorialRepository;
import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.application.port.out.LearningCandidateEvidenceRepository;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.AuthoringDraft.Receipt;
import com.laoban.learning.domain.AuthoringDraft.Snapshot;
import com.laoban.learning.domain.CandidateEvidence;
import com.laoban.learning.domain.D1Authoring;
import com.laoban.learning.domain.D1Authoring.Collection;
import com.laoban.learning.domain.D1Authoring.Operation;
import com.laoban.learning.domain.D1Authoring.Summary;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.UUID;

@Service
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.d1.enabled", havingValue = "true")
@Transactional(isolation = Isolation.READ_COMMITTED, timeout = 30)
public class D1AuthoringServiceImpl implements D1AuthoringService {
    private final LearningAuthoringDraftRepository drafts;
    private final D1AuthoringRepository items;
    private final D1AuthoringCodec codec;
    private final D1EditorialCodec editorialCodec;
    private final D1EditorialRepository editorial;
    private final LearningCandidateEvidenceRepository evidence;

    public D1AuthoringServiceImpl(
            LearningAuthoringDraftRepository drafts,
            D1AuthoringRepository items,
            D1AuthoringCodec codec,
            D1EditorialCodec editorialCodec,
            D1EditorialRepository editorial,
            LearningCandidateEvidenceRepository evidence) {
        this.drafts = drafts;
        this.items = items;
        this.codec = codec;
        this.editorialCodec = editorialCodec;
        this.editorial = editorial;
        this.evidence = evidence;
    }

    @Override
    public Summary create(Actor actor, UUID levelId, byte[] raw) {
        authorize(actor);
        var request = codec.create(raw);
        var command = request.root();
        require(
                levelId.equals(command.dependency().levelId()),
                "INVALID_CONTENT",
                "Level differs from dependency");
        require(
                request.expectedActive() == null && request.baseRelease() == null,
                "INCOMPATIBLE_CLIENT",
                "Base release editing requires approved learning publication");
        require(
                drafts.lockCatalog(command.dependency()),
                "CATALOG_PIN_STALE",
                "Catalog dependency stale");
        String pin = D1AuthoringPin.create(request.payloadDigest());
        var prior = drafts.receipt(actor.userId(), "CREATE", levelId, command.requestId());
        if (prior.isPresent()) return replay(prior.get(), pin);
        require(
                !drafts.openDraftExists(levelId),
                "OPEN_DRAFT_EXISTS",
                "Only one open draft per level");
        UUID id = UUID.randomUUID();
        drafts.insertDraft(id, UUID.randomUUID(), actor.userId(), command);
        items.register(id);
        drafts.record(
                actor.userId(), "CREATE", levelId, command.requestId(), new Receipt(id, 1, pin));
        drafts.audit(actor.userId(), id, "LEARNING_D1_CREATE", null, 1, command.reason());
        return Summary.from(find(id, false), 1);
    }

    @Override
    public Summary get(Actor actor, UUID draftId) {
        var draft = lock(actor, draftId);
        return Summary.from(draft, draft.version());
    }

    @Override
    public Summary apply(Actor actor, UUID draftId, byte[] raw) {
        var draft = lock(actor, draftId);
        var request = codec.apply(raw);
        String pin = D1AuthoringPin.apply(request.payloadDigest());
        var prior = drafts.receipt(actor.userId(), "APPLY", draftId, request.requestId());
        if (prior.isPresent()) return replay(prior.get(), pin);
        require(
                !draft.closed()
                        && draft.version() == request.version()
                        && draft.version() < D1Authoring.MAX_REVISION,
                "STALE_DRAFT_VERSION",
                "Draft is stale or closed");
        var changed = new HashSet<String>();
        for (var command : request.commands()) {
            require(
                    changed.add(command.collection().name() + ":" + command.itemId()),
                    "INVALID_CONTENT",
                    "Only one command per item in an atomic batch");
            var current = items.current(draftId, command.collection(), command.itemId());
            if (command.operation() == Operation.APPEND) {
                require(current.isEmpty(), "STALE_ITEM", "Item already exists");
            } else {
                require(
                        current.filter(command.expected()::equals).isPresent(),
                        "STALE_ITEM",
                        "Expected revision differs");
                require(
                        items.deactivate(draftId, command.collection(), command.expected()),
                        "STALE_ITEM",
                        "Item changed");
            }
            if (command.operation() != Operation.REMOVE) {
                var value = command.value();
                require(
                        value.ref().id().equals(command.itemId()),
                        "INVALID_CONTENT",
                        "Update cannot change identity");
                require(
                        value.ref().revision()
                                > items.highestRevision(
                                        draftId, command.collection(), command.itemId()),
                        "STALE_ITEM",
                        "Revision must advance past all historical revisions");
                items.insert(draftId, actor.userId(), value);
            }
        }
        require(
                drafts.advance(draftId, draft.version()),
                "STALE_DRAFT_VERSION",
                "Draft CAS failed");
        long version = draft.version() + 1;
        drafts.record(
                actor.userId(),
                "APPLY",
                draftId,
                request.requestId(),
                new Receipt(draftId, version, pin));
        drafts.audit(
                actor.userId(),
                draftId,
                "LEARNING_D1_APPLY",
                draft.version(),
                version,
                "Atomic D1 author commands");
        return Summary.from(draft, version);
    }

    @Override
    public String list(
            Actor actor, UUID draftId, String collection, long version, int limit, String cursor) {
        var draft = lock(actor, draftId);
        require(draft.version() == version, "STALE_DRAFT_VERSION", "Draft changed");
        require(limit >= 1 && limit <= 100, "INVALID_REQUEST", "Invalid page limit");
        Collection kind;
        UUID after = null;
        try {
            kind = Collection.valueOf(collection);
            if (cursor != null) {
                String[] parts = cursor.split(":", -1);
                require(
                        parts.length == 4
                                && parts[0].equals(draftId.toString())
                                && parts[1].equals(collection)
                                && parts[2].equals(Long.toString(version)),
                        "STALE_DRAFT_VERSION",
                        "Cursor is not bound to this draft version");
                after = UUID.fromString(parts[3]);
                require(after.toString().equals(parts[3]), "INVALID_REQUEST", "Invalid cursor");
            }
        } catch (IllegalArgumentException e) {
            throw new LearningValidationException(
                    "INVALID_REQUEST", "Invalid collection or cursor");
        }
        var rows = items.list(draftId, kind, after, limit + 1);
        boolean more = rows.size() > limit;
        var page = java.util.List.copyOf(rows.subList(0, Math.min(limit, rows.size())));
        String next =
                more
                        ? draftId
                                + ":"
                                + kind.name()
                                + ":"
                                + version
                                + ":"
                                + page.getLast().ref().id()
                        : null;
        String context = editorial.contextDigest(draft);
        var views = new java.util.HashMap<UUID, java.util.List<D1Editorial.View>>();
        for (var item : page) views.put(item.ref().id(), views(draft, context, item));
        return codec.page(new D1Authoring.Page(version, page, next), views);
    }

    @Override
    public D1Editorial.Receipt review(Actor actor, UUID draftId, byte[] raw) {
        authorize(actor);
        require(
                evidence.lockDuty(actor.userId(), CandidateEvidence.Duty.EDITORIAL),
                "FORBIDDEN",
                "Editorial duty required");
        var draft = lock(actor, draftId);
        var request = editorialCodec.review(raw);
        require(
                !evidence.hasEdited(actor.userId(), draftId)
                        && !editorial.hasAuthored(draftId, actor.userId()),
                "FORBIDDEN",
                "Draft authors cannot review their own content");
        var prior = evidence.receipt(actor.userId(), draftId, request.requestId());
        if (prior.isPresent()) {
            require(
                    prior.get().operation().equals("D1_REVIEW")
                            && prior.get().payloadPin().equals(request.requestDigest()),
                    "IDEMPOTENCY_CONFLICT",
                    "Changed review request");
            return D1Editorial.Receipt.from(
                    editorial
                            .review(draftId, prior.get().resultId())
                            .orElseThrow(
                                    () ->
                                            new LearningValidationException(
                                                    "INVALID_CONTENT", "Review receipt missing")));
        }
        require(
                !draft.closed()
                        && draft.version() == request.version()
                        && draft.dependency().equals(request.dependency()),
                "STALE_DRAFT_VERSION",
                "Review draft or dependency stale");
        String context = editorial.contextDigest(draft);
        require(context.equals(request.contextDigest()), "REVIEW_STALE", "Catalog context changed");
        var collection =
                request.kind().equals("bundles")
                        ? Collection.templates
                        : Collection.valueOf(request.kind());
        var item =
                editorial
                        .item(draftId, collection, request.parentId())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "DRAFT_NOT_FOUND", "Review subject missing"));
        require(
                item.ref().revision() == request.parentRevision(),
                "REVIEW_STALE",
                "Item revision changed");
        var subject =
                views(draft, context, item).stream()
                        .map(D1Editorial.View::subject)
                        .filter(
                                x ->
                                        x.key().equals(request.subjectKey())
                                                && x.canonicalSubject()
                                                        .equals(request.canonicalSubject()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "REVIEW_STALE", "Exact review subject missing"));
        require(
                subject.bodyDigest().equals(request.bodyDigest()),
                "REVIEW_STALE",
                "Item body changed");
        require(
                !request.decision().equals("APPROVED") || subject.approvalAllowed(),
                "INVALID_CONTENT",
                "Bundle review or trusted audio attestation missing");
        UUID id = UUID.randomUUID();
        String digest =
                editorialCodec.reviewDigest(
                        draft, context, subject, id, actor.userId(), request.decision());
        var review =
                new D1Editorial.Review(
                        id,
                        draftId,
                        draft.version(),
                        subject.key(),
                        subject.canonicalSubject(),
                        subject.bodyDigest(),
                        context,
                        actor.userId(),
                        request.decision(),
                        digest,
                        true);
        editorial.insert(review, request.evidenceRef());
        evidence.record(
                actor.userId(),
                draftId,
                request.requestId(),
                new CandidateEvidence.Receipt("D1_REVIEW", request.requestDigest(), id));
        drafts.audit(
                actor.userId(),
                draftId,
                "LEARNING_D1_ITEM_REVIEW",
                draft.version(),
                draft.version(),
                "Editorial evidence only");
        return D1Editorial.Receipt.from(review);
    }

    @Override
    public String validate(Actor actor, UUID draftId, byte[] raw) {
        var draft = lock(actor, draftId);
        var request = editorialCodec.validate(raw);
        var prior = evidence.receipt(actor.userId(), draftId, request.requestId());
        if (prior.isPresent()) {
            require(
                    prior.get().operation().equals("D1_VALIDATE")
                            && prior.get().payloadPin().equals(request.requestDigest()),
                    "IDEMPOTENCY_CONFLICT",
                    "Changed validation request");
            return editorial
                    .diagnostic(draftId, prior.get().resultId())
                    .orElseThrow(
                            () ->
                                    new LearningValidationException(
                                            "INVALID_CONTENT", "Diagnostic receipt missing"));
        }
        require(
                !draft.closed()
                        && draft.version() == request.version()
                        && request.expectedActive() == null,
                "STALE_DRAFT_VERSION",
                "Validation version stale or active release not supported");
        String context = editorial.contextJson(draft);
        String report = editorialCodec.diagnostic(draft, context, editorial.allItems(draftId));
        UUID id = UUID.randomUUID();
        editorial.diagnostic(id, draftId, draft.version(), actor.userId(), report);
        evidence.record(
                actor.userId(),
                draftId,
                request.requestId(),
                new CandidateEvidence.Receipt("D1_VALIDATE", request.requestDigest(), id));
        drafts.audit(
                actor.userId(),
                draftId,
                "LEARNING_D1_DIAGNOSTIC",
                draft.version(),
                draft.version(),
                "Invalid diagnostic; no publication authority");
        return report;
    }

    private java.util.List<D1Editorial.View> views(
            Snapshot draft, String context, D1Authoring.Item item) {
        var result = new java.util.ArrayList<D1Editorial.View>();
        var subjects = editorialCodec.subjects(item);
        if (item.collection() == Collection.templates) {
            for (var subject : subjects)
                if (subject.kind().equals("bundles")) result.add(view(draft, context, subject));
            result.add(view(draft, context, editorialCodec.templateSubject(item, result)));
        } else for (var subject : subjects) result.add(view(draft, context, subject));
        return java.util.List.copyOf(result);
    }

    private D1Editorial.View view(Snapshot draft, String context, D1Editorial.Subject subject) {
        var latest = editorial.latest(draft.id(), subject.key());
        if (latest.isEmpty()) return new D1Editorial.View(subject, "PENDING", null, null);
        var row = latest.get();
        if (!row.current(subject, draft.version(), context)
                || !row.reviewDigest().equals(editorialCodec.reviewDigest(draft, context, subject,
                        row.id(), row.reviewerId(), row.decision()))
                || row.decision().equals("APPROVED") && !subject.approvalAllowed())
            return new D1Editorial.View(subject, "STALE", null, null);
        return new D1Editorial.View(subject, row.decision(), row.id(), row.reviewDigest());
    }

    private void authorize(Actor actor) {
        require(
                actor != null && drafts.lockActiveAdmin(actor),
                "ADMIN_REQUIRED",
                "Current active admin session required");
    }

    private Snapshot find(UUID id, boolean lock) {
        return drafts.find(id, lock)
                .orElseThrow(
                        () ->
                                new LearningValidationException(
                                        "DRAFT_NOT_FOUND", "Draft not found"));
    }

    private Snapshot lock(Actor actor, UUID id) {
        authorize(actor);
        var initial = find(id, false);
        require(
                drafts.lockCatalog(initial.dependency()),
                "CATALOG_PIN_STALE",
                "Catalog dependency stale");
        var draft = find(id, true);
        require(items.isD1(id), "DRAFT_NOT_FOUND", "D1 draft not found");
        return draft;
    }

    private Summary replay(Receipt prior, String pin) {
        require(
                prior.payloadDigest().equals(pin),
                "IDEMPOTENCY_CONFLICT",
                "Changed request payload");
        require(
                items.isD1(prior.draftId()),
                "IDEMPOTENCY_CONFLICT",
                "Request belongs to another authoring mode");
        return Summary.from(find(prior.draftId(), false), prior.version());
    }

    private static final class D1AuthoringPin {
        static String create(String digest) {
            return com.laoban.learning.domain.CanonicalDigest.sha256Hex(
                    java.util.List.of("d1-create-v1", digest));
        }

        static String apply(String digest) {
            return com.laoban.learning.domain.CanonicalDigest.sha256Hex(
                    java.util.List.of("d1-apply-v1", digest));
        }
    }
}
