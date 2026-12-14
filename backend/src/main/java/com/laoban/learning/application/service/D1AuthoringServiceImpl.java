package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.D1AuthoringService;
import com.laoban.learning.application.port.in.D1MediaIntegrityService;
import com.laoban.learning.application.port.out.D1AuthoringCodec;
import com.laoban.learning.application.port.out.D1AuthoringRepository;
import com.laoban.learning.application.port.out.D1CandidatePublicationRepository;
import com.laoban.learning.application.port.out.D1CandidateValidationCodec;
import com.laoban.learning.application.port.out.D1CandidateValidationRepository;
import com.laoban.learning.application.port.out.D1EditorialCodec;
import com.laoban.learning.application.port.out.D1EditorialRepository;
import com.laoban.learning.application.port.out.D1MediaEvidenceRepository;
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
import com.laoban.learning.domain.D1CandidatePublication;
import com.laoban.learning.domain.D1CandidateValidation;
import com.laoban.learning.domain.D1Editorial;
import com.laoban.learning.domain.D1MediaEvidence;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final D1MediaIntegrityService media;
    private final D1MediaEvidenceRepository mediaEvidence;
    private final TransactionTemplate tx;
    private final D1CandidatePublicationRepository publication;
    private final D1CandidateValidationRepository validation;
    private final D1CandidateValidationCodec validationCodec;
    private final com.laoban.learning.application.port.out.D1MaterializationRepository
            materializations;

    public D1AuthoringServiceImpl(
            LearningAuthoringDraftRepository drafts,
            D1AuthoringRepository items,
            D1AuthoringCodec codec,
            D1EditorialCodec editorialCodec,
            D1EditorialRepository editorial,
            LearningCandidateEvidenceRepository evidence,
            D1MediaIntegrityService media,
            D1MediaEvidenceRepository mediaEvidence,
            PlatformTransactionManager manager,
            com.laoban.learning.application.port.out.D1MaterializationRepository materializations,
            D1CandidateValidationRepository validation,
            D1CandidateValidationCodec validationCodec,
            D1CandidatePublicationRepository publication) {
        this.drafts = drafts;
        this.items = items;
        this.codec = codec;
        this.editorialCodec = editorialCodec;
        this.editorial = editorial;
        this.evidence = evidence;
        this.media = media;
        this.mediaEvidence = mediaEvidence;
        this.materializations = materializations;
        this.validation = validation;
        this.validationCodec = validationCodec;
        this.publication = publication;
        this.tx = new TransactionTemplate(manager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setTimeout(30);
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
        String contextJson = editorial.contextJson(draft);
        String context = editorialCodec.contextDigest(contextJson);
        var views = new java.util.HashMap<UUID, java.util.List<D1Editorial.View>>();
        for (var item : page) views.put(item.ref().id(), views(draft, context, contextJson, item));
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
        String contextJson = editorial.contextJson(draft);
        String context = editorialCodec.contextDigest(contextJson);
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
                views(draft, context, contextJson, item).stream()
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
    public D1Editorial.RightsReceipt rights(Actor actor, UUID draftId, byte[] raw) {
        authorize(actor);
        require(
                evidence.lockDuty(actor.userId(), CandidateEvidence.Duty.RIGHTS),
                "FORBIDDEN",
                "Rights duty required");
        var draft = lock(actor, draftId);
        var request = editorialCodec.rights(raw);
        require(
                !evidence.hasEdited(actor.userId(), draftId)
                        && !editorial.hasAuthored(draftId, actor.userId()),
                "FORBIDDEN",
                "Authors cannot decide their own draft rights");
        var prior = evidence.receipt(actor.userId(), draftId, request.requestId());
        if (prior.isPresent()) {
            require(
                    prior.get().operation().equals("D1_RIGHTS")
                            && prior.get().payloadPin().equals(request.requestDigest()),
                    "IDEMPOTENCY_CONFLICT",
                    "Changed rights request");
            return D1Editorial.RightsReceipt.from(
                    editorial
                            .rights(draftId, prior.get().resultId())
                            .orElseThrow(
                                    () ->
                                            new LearningValidationException(
                                                    "INVALID_CONTENT", "Rights receipt missing")));
        }
        require(
                draft.version() == request.version(),
                "STALE_DRAFT_VERSION",
                "Draft version changed");
        if (draft.closed()) {
            var release =
                    publication
                            .release(draft.reservedReleaseId())
                            .orElseThrow(
                                    () ->
                                            new LearningValidationException(
                                                    "RIGHTS_STALE", "Sealed candidate missing"));
            var report = validation.report(draftId, release.reportId()).orElseThrow();
            var original = editorial.rights(draftId, report.rightsId()).orElseThrow();
            var latest = editorial.latestRights(draftId).orElseThrow();
            require(
                    "RESTRICTED".equals(request.status())
                            && !request.offlineAllowed()
                            && original.pins().contentDigest().equals(request.contentDigest())
                            && latest.id().equals(request.expectedDecisionId()),
                    "RIGHTS_STALE",
                    "Sealed candidate permits restriction only");
            var restriction =
                    new D1Editorial.RightsDecision(
                            UUID.randomUUID(),
                            draftId,
                            draft.version(),
                            draft.reservedReleaseId(),
                            original.pins(),
                            request.status(),
                            false,
                            actor.userId(),
                            latest.id(),
                            true);
            editorial.insertRights(restriction, request.evidenceRef());
            evidence.record(
                    actor.userId(),
                    draftId,
                    request.requestId(),
                    new CandidateEvidence.Receipt(
                            "D1_RIGHTS", request.requestDigest(), restriction.id()));
            drafts.audit(
                    actor.userId(),
                    draftId,
                    "LEARNING_D1_DRAFT_RIGHTS",
                    draft.version(),
                    draft.version(),
                    "Sealed candidate restricted");
            return D1Editorial.RightsReceipt.from(restriction);
        }
        String contextJson = editorial.contextJson(draft);
        String context = editorialCodec.contextDigest(contextJson);
        var latest = editorial.latestForDraft(draftId);
        require(latest.size() <= 40000, "PAYLOAD_TOO_LARGE", "Review graph exceeds bound");
        var reviews = new java.util.HashMap<String, D1Editorial.Review>();
        for (var review : latest) reviews.put(review.subjectKey(), review);
        var graph = new java.util.ArrayList<D1Editorial.ItemReviews>();
        var approvingIds = new java.util.HashSet<UUID>();
        for (var item : editorial.allItems(draftId)) {
            var current = views(draft, context, contextJson, item, reviews);
            graph.add(new D1Editorial.ItemReviews(item, current));
            for (var v : current) if ("APPROVED".equals(v.state())) approvingIds.add(v.reviewId());
        }
        require(
                latest.stream()
                        .noneMatch(
                                r ->
                                        approvingIds.contains(r.id())
                                                && r.reviewerId().equals(actor.userId())),
                "FORBIDDEN",
                "Editorial and rights decision actors must be distinct");
        var pins = editorialCodec.reviewedPins(draft, contextJson, graph);
        require(
                pins.fullyReviewed() && pins.contentDigest().equals(request.contentDigest()),
                "REVIEW_STALE",
                "Exact fully reviewed content digest required");
        var previous = editorial.latestRights(draftId);
        require(
                java.util.Objects.equals(
                        previous.map(D1Editorial.RightsDecision::id).orElse(null),
                        request.expectedDecisionId()),
                "RIGHTS_STALE",
                "Current rights decision changed");
        var decision =
                new D1Editorial.RightsDecision(
                        UUID.randomUUID(),
                        draftId,
                        draft.version(),
                        draft.reservedReleaseId(),
                        pins,
                        request.status(),
                        request.offlineAllowed(),
                        actor.userId(),
                        request.expectedDecisionId(),
                        true);
        editorial.insertRights(decision, request.evidenceRef());
        evidence.record(
                actor.userId(),
                draftId,
                request.requestId(),
                new CandidateEvidence.Receipt("D1_RIGHTS", request.requestDigest(), decision.id()));
        drafts.audit(
                actor.userId(),
                draftId,
                "LEARNING_D1_DRAFT_RIGHTS",
                draft.version(),
                draft.version(),
                "Draft-scoped rights decision; no publication or media grant");
        return D1Editorial.RightsReceipt.from(decision);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String validate(Actor actor, UUID draftId, byte[] raw) {
        var request = editorialCodec.validate(raw);
        String replay =
                tx.execute(
                        status -> {
                            var draft = lock(actor, draftId);
                            var previous = diagnosticReplay(actor, draftId, request);
                            if (previous != null) return previous;
                            require(
                                    !draft.closed()
                                            && draft.version() == request.version()
                                            && request.expectedActive() == null,
                                    "STALE_DRAFT_VERSION",
                                    "Validation version stale or active release not supported");
                            return null;
                        });
        if (replay != null) return replay;
        // No surrounding DB transaction during physical reads. Recheck the exact snapshot in final
        // tx.
        var verified = media.check(actor, draftId, request.version());
        return tx.execute(
                status -> {
                    var draft = lock(actor, draftId);
                    String previous = diagnosticReplay(actor, draftId, request);
                    if (previous != null) return previous;
                    require(
                            !draft.closed()
                                    && draft.version() == request.version()
                                    && request.expectedActive() == null,
                            "STALE_DRAFT_VERSION",
                            "Draft changed during validation");
                    require(
                            verified.snapshot().equals(mediaEvidence.capture(draft)),
                            "STALE_EVIDENCE",
                            "Media metadata or rights changed after byte verification");
                    String contextJson = editorial.contextJson(draft);
                    String context = editorialCodec.contextDigest(contextJson);
                    var latest = editorial.latestForDraft(draftId);
                    require(
                            latest.size() <= 40000,
                            "PAYLOAD_TOO_LARGE",
                            "Review graph exceeds bound");
                    var reviews = new java.util.HashMap<String, D1Editorial.Review>();
                    for (var review : latest) reviews.put(review.subjectKey(), review);
                    var graph = new java.util.ArrayList<D1Editorial.ItemReviews>();
                    for (var item : editorial.allItems(draftId))
                        graph.add(
                                new D1Editorial.ItemReviews(
                                        item, views(draft, context, contextJson, item, reviews)));
                    String report =
                            editorialCodec.diagnostic(
                                    draft,
                                    contextJson,
                                    graph,
                                    verified,
                                    editorial.latestRights(draftId).orElse(null));
                    UUID id = UUID.randomUUID();
                    editorial.diagnostic(id, draftId, draft.version(), actor.userId(), report);
                    evidence.record(
                            actor.userId(),
                            draftId,
                            request.requestId(),
                            new CandidateEvidence.Receipt(
                                    "D1_VALIDATE", request.requestDigest(), id));
                    drafts.audit(
                            actor.userId(),
                            draftId,
                            "LEARNING_D1_DIAGNOSTIC",
                            draft.version(),
                            draft.version(),
                            "Invalid diagnostic; no publication authority");
                    return report;
                });
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public com.laoban.learning.domain.D1Materialization.Receipt materialize(
            Actor actor, UUID draftId, long version) {
        var verified = media.check(actor, draftId, version);
        return tx.execute(
                status -> {
                    var draft = lock(actor, draftId);
                    require(
                            !draft.closed() && draft.version() == version,
                            "STALE_DRAFT_VERSION",
                            "Draft changed");
                    require(
                            verified.mediaChecksPass()
                                    && verified.snapshot().equals(mediaEvidence.capture(draft)),
                            "STALE_EVIDENCE",
                            "Current complete media evidence required");
                    String contextJson = editorial.contextJson(draft);
                    String context = editorialCodec.contextDigest(contextJson);
                    var latest = editorial.latestForDraft(draftId);
                    require(
                            latest.size() <= 40000,
                            "PAYLOAD_TOO_LARGE",
                            "Review graph exceeds bound");
                    var reviews = new java.util.HashMap<String, D1Editorial.Review>();
                    for (var review : latest) reviews.put(review.subjectKey(), review);
                    var graph = new java.util.ArrayList<D1Editorial.ItemReviews>();
                    for (var item : editorial.allItems(draftId))
                        graph.add(
                                new D1Editorial.ItemReviews(
                                        item, views(draft, context, contextJson, item, reviews)));
                    var plan = editorialCodec.materialization(draft, contextJson, graph);
                    return materializations.write(draft, actor.userId(), plan);
                });
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public D1CandidateValidation.Report prepareCandidateValidation(
            Actor actor, UUID draftId, long version, UUID requestId) {
        require(
                requestId != null && version > 0 && version <= D1Authoring.MAX_REVISION,
                "INVALID_REQUEST",
                "Exact candidate report request required");
        String pin = CandidateEvidence.digest("D1_CANDIDATE_REPORT", draftId, version);
        var replay =
                tx.execute(
                        status -> {
                            lock(actor, draftId);
                            var prior =
                                    validationReceipt(
                                            actor, draftId, requestId, "D1_CANDIDATE_REPORT", pin);
                            return prior == null
                                    ? null
                                    : validation.report(draftId, prior).orElseThrow();
                        });
        if (replay != null) return replay;
        var verified = media.check(actor, draftId, version);
        return tx.execute(
                status -> {
                    var draft = lock(actor, draftId);
                    var prior =
                            validationReceipt(
                                    actor, draftId, requestId, "D1_CANDIDATE_REPORT", pin);
                    if (prior != null) return validation.report(draftId, prior).orElseThrow();
                    var report = currentCandidateReport(draft, actor, version, verified);
                    validation.insert(report);
                    evidence.record(
                            actor.userId(),
                            draftId,
                            requestId,
                            new CandidateEvidence.Receipt("D1_CANDIDATE_REPORT", pin, report.id()));
                    drafts.audit(
                            actor.userId(),
                            draftId,
                            "LEARNING_D1_CANDIDATE_REPORT",
                            version,
                            version,
                            "Internal candidate evidence; no publication authority");
                    return report;
                });
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public D1CandidateValidation.Decision reviewCandidateValidation(
            Actor actor, UUID draftId, D1CandidateValidation.Review command) {
        require(command != null, "INVALID_REQUEST", "Candidate approval request required");
        String pin =
                CandidateEvidence.digest(
                        "D1_CANDIDATE_APPROVAL",
                        draftId,
                        command.version(),
                        command.reportId(),
                        command.reportDigest(),
                        command.expectedPreviousId(),
                        command.result(),
                        command.evidenceRef());
        var replay =
                tx.execute(
                        status -> {
                            lock(actor, draftId);
                            require(
                                    evidence.lockDuty(
                                            actor.userId(), CandidateEvidence.Duty.REHEARSAL),
                                    "FORBIDDEN",
                                    "Candidate validation review duty required");
                            var prior =
                                    validationReceipt(
                                            actor,
                                            draftId,
                                            command.requestId(),
                                            "D1_CANDIDATE_APPROVAL",
                                            pin);
                            return prior == null
                                    ? null
                                    : validation.decision(draftId, prior).orElseThrow();
                        });
        if (replay != null) return replay;
        var verified = media.check(actor, draftId, command.version());
        return tx.execute(
                status -> {
                    var draft = lock(actor, draftId);
                    require(
                            evidence.lockDuty(actor.userId(), CandidateEvidence.Duty.REHEARSAL),
                            "FORBIDDEN",
                            "Candidate validation review duty required");
                    var prior =
                            validationReceipt(
                                    actor,
                                    draftId,
                                    command.requestId(),
                                    "D1_CANDIDATE_APPROVAL",
                                    pin);
                    if (prior != null) return validation.decision(draftId, prior).orElseThrow();
                    var report =
                            validation
                                    .latest(draftId)
                                    .orElseThrow(
                                            () ->
                                                    new LearningValidationException(
                                                            "VALIDATION_STALE",
                                                            "Candidate report missing"));
                    require(
                            report.id().equals(command.reportId())
                                    && report.version() == command.version()
                                    && report.payload().digest().equals(command.reportDigest()),
                            "VALIDATION_STALE",
                            "Latest exact candidate report required");
                    require(
                            !report.actorId().equals(actor.userId())
                                    && !evidence.hasEdited(actor.userId(), draftId)
                                    && !editorial.hasAuthored(draftId, actor.userId()),
                            "FORBIDDEN",
                            "Independent validation reviewer required");
                    var current = currentCandidateReport(draft, actor, command.version(), verified);
                    require(
                            report.materializationId().equals(current.materializationId())
                                    && report.rightsId().equals(current.rightsId())
                                    && report.payload().equals(current.payload()),
                            "VALIDATION_STALE",
                            "Candidate report pins changed");
                    require(
                            java.util.Objects.equals(
                                    validation
                                            .latestDecision(report.id())
                                            .map(D1CandidateValidation.Decision::id)
                                            .orElse(null),
                                    command.expectedPreviousId()),
                            "VALIDATION_STALE",
                            "Candidate approval decision changed");
                    var rights = editorial.latestRights(draftId).orElseThrow();
                    require(
                            !rights.actorId().equals(actor.userId())
                                    && editorial.latestForDraft(draftId).stream()
                                            .noneMatch(
                                                    r ->
                                                            r.decision().equals("APPROVED")
                                                                    && r.reviewerId()
                                                                            .equals(
                                                                                    actor
                                                                                            .userId())),
                            "FORBIDDEN",
                            "Editorial, rights and validation reviewers must be distinct");
                    UUID id = UUID.randomUUID();
                    String digest =
                            command.result() == D1CandidateValidation.Result.APPROVED
                                    ? validationCodec.approve(report, id, actor.userId())
                                    : null;
                    var decision =
                            new D1CandidateValidation.Decision(
                                    id,
                                    draftId,
                                    report.id(),
                                    actor.userId(),
                                    command.result(),
                                    digest,
                                    command.expectedPreviousId());
                    validation.insertDecision(decision, command.evidenceRef());
                    evidence.record(
                            actor.userId(),
                            draftId,
                            command.requestId(),
                            new CandidateEvidence.Receipt("D1_CANDIDATE_APPROVAL", pin, id));
                    drafts.audit(
                            actor.userId(),
                            draftId,
                            "LEARNING_D1_CANDIDATE_APPROVAL",
                            draft.version(),
                            draft.version(),
                            "Candidate decision; no publication authority");
                    return decision;
                });
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public D1CandidatePublication.Event activateCandidate(
            Actor actor, UUID draftId, D1CandidatePublication.Command command) {
        require(command != null, "INVALID_REQUEST", "Candidate activation request required");
        String operation =
                command.action() == D1CandidatePublication.Action.PUBLISH
                        ? "D1_CANDIDATE_PUBLISH"
                        : "D1_CANDIDATE_ROLLBACK";
        String pin = command.pin(draftId);
        var replay =
                tx.execute(
                        status -> {
                            authorize(actor);
                            require(
                                    evidence.lockDuty(
                                            actor.userId(), CandidateEvidence.Duty.REHEARSAL),
                                    "FORBIDDEN",
                                    "Candidate publication duty required");
                            var prior =
                                    validationReceipt(
                                            actor, draftId, command.requestId(), operation, pin);
                            return prior == null ? null : publication.event(prior).orElseThrow();
                        });
        if (replay != null) return replay;
        boolean historical = command.action() == D1CandidatePublication.Action.ROLLBACK;
        var verified =
                historical
                        ? media.checkHistorical(actor, draftId, command.version())
                        : media.check(actor, draftId, command.version());
        return tx.execute(
                status -> {
                    var draft = lock(actor, draftId);
                    require(
                            evidence.lockDuty(actor.userId(), CandidateEvidence.Duty.REHEARSAL),
                            "FORBIDDEN",
                            "Candidate publication duty required");
                    var prior =
                            validationReceipt(actor, draftId, command.requestId(), operation, pin);
                    if (prior != null) return publication.event(prior).orElseThrow();
                    var active = publication.active(draft.dependency().levelId());
                    var sealed = publication.release(draft.reservedReleaseId());
                    long sequence =
                            D1CandidatePublication.next(
                                    command, active, draft.reservedReleaseId(), sealed.isPresent());
                    require(
                            draft.closed() == historical && draft.version() == command.version(),
                            "STALE_DRAFT_VERSION",
                            "Candidate draft state changed");
                    var report =
                            validation
                                    .latest(draftId)
                                    .orElseThrow(
                                            () ->
                                                    new LearningValidationException(
                                                            "VALIDATION_STALE",
                                                            "Candidate report missing"));
                    var decision =
                            validation
                                    .latestDecision(report.id())
                                    .orElseThrow(
                                            () ->
                                                    new LearningValidationException(
                                                            "VALIDATION_STALE",
                                                            "Candidate approval missing"));
                    require(
                            report.id().equals(command.reportId())
                                    && report.payload().digest().equals(command.reportDigest())
                                    && decision.id().equals(command.decisionId())
                                    && decision.result() == D1CandidateValidation.Result.APPROVED
                                    && command.approvalDigest().equals(decision.approvalDigest())
                                    && command.approvalDigest()
                                            .equals(
                                                    validationCodec.approve(
                                                            report,
                                                            decision.id(),
                                                            decision.reviewerId()))
                                    && !decision.reviewerId().equals(actor.userId())
                                    && evidence.lockDuty(
                                            decision.reviewerId(),
                                            CandidateEvidence.Duty.REHEARSAL),
                            "VALIDATION_STALE",
                            "Exact current independent candidate approval required");
                    var current =
                            candidateReport(draft, actor, command.version(), verified, historical);
                    require(
                            report.version() == command.version()
                                    && report.materializationId()
                                            .equals(current.materializationId())
                                    && report.rightsId().equals(current.rightsId())
                                    && report.payload().equals(current.payload()),
                            "VALIDATION_STALE",
                            "Candidate report pins changed");
                    if (historical) {
                        var release = sealed.orElseThrow();
                        require(
                                release.draftId().equals(draftId)
                                        && release.reportId().equals(report.id())
                                        && release.decisionId().equals(decision.id()),
                                "VALIDATION_STALE",
                                "Sealed historical evidence changed");
                    } else {
                        publication.insertRelease(
                                new D1CandidatePublication.Release(
                                        draft.reservedReleaseId(),
                                        draftId,
                                        draft.dependency().levelId(),
                                        report.id(),
                                        decision.id(),
                                        actor.userId()));
                        require(
                                evidence.closeDraft(draftId, draft.version()),
                                "STALE_DRAFT_VERSION",
                                "Candidate draft could not close");
                    }
                    var event =
                            new D1CandidatePublication.Event(
                                    UUID.randomUUID(),
                                    draft.dependency().levelId(),
                                    draft.reservedReleaseId(),
                                    active.releaseId(),
                                    sequence,
                                    command.action(),
                                    actor.userId());
                    publication.insertEvent(event);
                    evidence.record(
                            actor.userId(),
                            draftId,
                            command.requestId(),
                            new CandidateEvidence.Receipt(operation, pin, event.id()));
                    drafts.audit(
                            actor.userId(),
                            draftId,
                            "LEARNING_D1_CANDIDATE_" + command.action(),
                            draft.version(),
                            draft.version(),
                            "Experimental activation; distribution disabled");
                    return event;
                });
    }

    private UUID validationReceipt(
            Actor actor, UUID draftId, UUID requestId, String operation, String pin) {
        var prior = evidence.receipt(actor.userId(), draftId, requestId);
        if (prior.isEmpty()) return null;
        require(
                prior.get().operation().equals(operation) && prior.get().payloadPin().equals(pin),
                "IDEMPOTENCY_CONFLICT",
                "Changed candidate validation command");
        return prior.get().resultId();
    }

    private D1CandidateValidation.Report currentCandidateReport(
            Snapshot draft, Actor actor, long version, D1MediaEvidence.Result verified) {
        return candidateReport(draft, actor, version, verified, false);
    }

    private D1CandidateValidation.Report candidateReport(
            Snapshot draft,
            Actor actor,
            long version,
            D1MediaEvidence.Result verified,
            boolean historical) {
        require(
                draft.closed() == historical && draft.version() == version,
                "STALE_DRAFT_VERSION",
                "Draft changed");
        require(
                verified.mediaChecksPass()
                        && verified.snapshot().equals(mediaEvidence.capture(draft)),
                "STALE_EVIDENCE",
                "Current complete media evidence required");
        String contextJson = editorial.contextJson(draft);
        String context = editorialCodec.contextDigest(contextJson);
        var latest = editorial.latestForDraft(draft.id());
        require(latest.size() <= 40000, "PAYLOAD_TOO_LARGE", "Review graph exceeds bound");
        var reviews = new java.util.HashMap<String, D1Editorial.Review>();
        for (var review : latest) reviews.put(review.subjectKey(), review);
        var graph = new java.util.ArrayList<D1Editorial.ItemReviews>();
        for (var item : editorial.allItems(draft.id()))
            graph.add(
                    new D1Editorial.ItemReviews(
                            item, views(draft, context, contextJson, item, reviews)));
        var plan = editorialCodec.materialization(draft, contextJson, graph);
        var rights =
                editorial
                        .latestRights(draft.id())
                        .orElseThrow(
                                () ->
                                        new LearningValidationException(
                                                "RIGHTS_STALE", "Candidate rights missing"));
        var payload = validationCodec.report(draft, plan, verified, rights);
        var materialized = materializations.write(draft, actor.userId(), plan);
        return new D1CandidateValidation.Report(
                UUID.randomUUID(),
                draft.id(),
                version,
                materialized.id(),
                rights.id(),
                actor.userId(),
                payload);
    }

    private String diagnosticReplay(
            Actor actor, UUID draftId, D1Editorial.ValidateCommand request) {
        var prior = evidence.receipt(actor.userId(), draftId, request.requestId());
        if (prior.isEmpty()) return null;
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

    private java.util.List<D1Editorial.View> views(
            Snapshot draft, String context, String contextJson, D1Authoring.Item item) {
        return views(draft, context, contextJson, item, null);
    }

    private java.util.List<D1Editorial.View> views(
            Snapshot draft,
            String context,
            String contextJson,
            D1Authoring.Item item,
            java.util.Map<String, D1Editorial.Review> latest) {
        var result = new java.util.ArrayList<D1Editorial.View>();
        var subjects = editorialCodec.subjects(item);
        if (item.collection() == Collection.templates) {
            for (var subject : subjects)
                if (subject.kind().equals("bundles"))
                    result.add(view(draft, context, subject, latest));
            result.add(
                    view(
                            draft,
                            context,
                            editorialCodec.templateSubject(item, result, contextJson),
                            latest));
        } else for (var subject : subjects) result.add(view(draft, context, subject, latest));
        return java.util.List.copyOf(result);
    }

    private D1Editorial.View view(
            Snapshot draft,
            String context,
            D1Editorial.Subject subject,
            java.util.Map<String, D1Editorial.Review> current) {
        var latest =
                current == null
                        ? editorial.latest(draft.id(), subject.key())
                        : java.util.Optional.ofNullable(current.get(subject.key()));
        if (latest.isEmpty()) return new D1Editorial.View(subject, "PENDING", null, null);
        var row = latest.get();
        if (!row.current(subject, draft.version(), context)
                || !row.reviewDigest()
                        .equals(
                                editorialCodec.reviewDigest(
                                        draft,
                                        context,
                                        subject,
                                        row.id(),
                                        row.reviewerId(),
                                        row.decision()))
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
