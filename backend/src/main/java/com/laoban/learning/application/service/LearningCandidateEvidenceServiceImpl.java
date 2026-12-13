package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.LearningCandidateEvidenceService;
import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.application.port.out.LearningCandidateEvidenceRepository;
import com.laoban.learning.domain.AuthoringDraft;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.CandidateEvidence;
import com.laoban.learning.domain.CandidateEvidence.Activation;
import com.laoban.learning.domain.CandidateEvidence.ActivationAction;
import com.laoban.learning.domain.CandidateEvidence.Decision;
import com.laoban.learning.domain.CandidateEvidence.Duty;
import com.laoban.learning.domain.CandidateEvidence.Receipt;
import com.laoban.learning.domain.CandidateEvidence.Rehearse;
import com.laoban.learning.domain.CandidateEvidence.Report;
import com.laoban.learning.domain.CandidateEvidence.Result;
import com.laoban.learning.domain.CandidateEvidence.Review;
import com.laoban.learning.domain.CandidateEvidence.Seal;
import com.laoban.learning.domain.CandidateEvidence.Validate;
import com.laoban.learning.domain.LearningValidationException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.candidate.enabled", havingValue = "true")
@Transactional(isolation = Isolation.READ_COMMITTED, timeout = 30)
public class LearningCandidateEvidenceServiceImpl implements LearningCandidateEvidenceService {
    private final LearningAuthoringDraftRepository drafts;
    private final LearningCandidateEvidenceRepository evidence;

    public LearningCandidateEvidenceServiceImpl(
            LearningAuthoringDraftRepository drafts, LearningCandidateEvidenceRepository evidence) {
        this.drafts = drafts;
        this.evidence = evidence;
    }

    @Override
    public Result validate(Actor actor, Validate command) {
        require(command != null, "INVALID_COMMAND", "Validation command required");
        var draft = lockDraft(actor, command.draftId());
        var replay =
                replay(actor, draft.id(), command.requestId(), "VALIDATE", command.payloadPin());
        if (replay.isPresent()) return replay.get();
        requireOpenVersion(draft, command.version());
        var report = new Report(UUID.randomUUID(), capture(draft), actor.userId());
        evidence.insertReport(report);
        drafts.audit(
                actor.userId(),
                draft.id(),
                "LEARNING_CANDIDATE_VALIDATE",
                draft.version(),
                draft.version(),
                "Internal database evidence only");
        return record(
                actor,
                draft.id(),
                command.requestId(),
                "VALIDATE",
                command.payloadPin(),
                report.id());
    }

    @Override
    public Report getReport(Actor actor, UUID draftId, UUID reportId) {
        lockDraft(actor, draftId);
        return report(draftId, reportId);
    }

    @Override
    public Result review(Actor actor, Review command) {
        require(command != null && actor != null, "INVALID_COMMAND", "Review command required");
        require(drafts.lockActiveAdmin(actor), "ADMIN_REQUIRED", "Active admin session required");
        require(
                evidence.lockDuty(actor.userId(), command.duty()),
                "DUTY_REQUIRED",
                "Explicit duty required");
        var draft = lockAfterActor(command.draftId());
        require(
                !evidence.hasEdited(actor.userId(), draft.id()),
                "EDITOR_CANNOT_REVIEW",
                "An editor of this draft cannot review it");
        String operation = command.duty().name();
        var replay =
                replay(actor, draft.id(), command.requestId(), operation, command.payloadPin());
        if (replay.isPresent()) return replay.get();
        requireOpenVersion(draft, command.version());
        Report report = latestReport(draft.id(), command.reportId());
        var current = capture(draft);
        CandidateEvidence.requireCurrent(report, current);
        if (command.approved()) {
            require(
                    current.databaseChecksPass(),
                    "VALIDATION_INCOMPLETE",
                    "Database checks failed");
        }
        UUID previous =
                evidence.latestDecision(report.id(), command.duty()).map(Decision::id).orElse(null);
        require(
                Objects.equals(previous, command.expectedPreviousId()),
                "STALE_REVIEW",
                "Decision changed");
        UUID id = UUID.randomUUID();
        evidence.insertDecision(id, actor.userId(), command);
        drafts.audit(
                actor.userId(),
                draft.id(),
                "LEARNING_CANDIDATE_REVIEW",
                draft.version(),
                draft.version(),
                operation + " evidence recorded; not a rights grant");
        return record(actor, draft.id(), command.requestId(), operation, command.payloadPin(), id);
    }

    @Override
    public Result rehearse(Actor actor, Rehearse command) {
        require(actor != null && command != null, "INVALID_COMMAND", "Rehearsal command required");
        // These immutable IDs are inspected before locks. Fresh latest checks follow under the
        // draft lock.
        Decision editorial = decision(command.editorialId());
        Decision rights = decision(command.rightsId());
        require(
                evidence.lockAdmins(actor.userId(), editorial.actorId(), rights.actorId()),
                "ADMIN_REQUIRED",
                "Publisher and reviewers must remain active admins");
        require(drafts.lockActiveAdmin(actor), "ADMIN_REQUIRED", "Active admin session required");
        require(
                evidence.lockDuty(actor.userId(), Duty.REHEARSAL)
                        && evidence.lockDuty(editorial.actorId(), Duty.EDITORIAL)
                        && evidence.lockDuty(rights.actorId(), Duty.RIGHTS),
                "DUTY_REQUIRED",
                "Current explicit duties required");
        var draft = lockAfterActor(command.draftId());
        String operation = command.action().name();
        var replay =
                replay(actor, draft.id(), command.requestId(), operation, command.payloadPin());
        if (replay.isPresent()) return replay.get();
        requireOpenVersion(draft, command.version());
        Report report = latestReport(draft.id(), command.reportId());
        CandidateEvidence.requireCurrent(report, capture(draft));
        CandidateEvidence.requireApprovals(report, editorial, rights);
        require(
                !evidence.hasEdited(editorial.actorId(), draft.id())
                        && !evidence.hasEdited(rights.actorId(), draft.id()),
                "EDITOR_CANNOT_REVIEW",
                "Reviewers must not be draft editors");
        require(
                evidence.latestDecision(report.id(), Duty.EDITORIAL)
                                .map(Decision::id)
                                .filter(editorial.id()::equals)
                                .isPresent()
                        && evidence.latestDecision(report.id(), Duty.RIGHTS)
                                .map(Decision::id)
                                .filter(rights.id()::equals)
                                .isPresent(),
                "STALE_REVIEW",
                "A decision is no longer current");
        // Record preflight only. No active pointer, draft closure, public release or entitlement.
        UUID id = UUID.randomUUID();
        evidence.insertRehearsal(id, actor.userId(), command);
        drafts.audit(
                actor.userId(),
                draft.id(),
                "LEARNING_CANDIDATE_REHEARSAL",
                draft.version(),
                draft.version(),
                operation + " database preflight; distribution denied");
        return record(actor, draft.id(), command.requestId(), operation, command.payloadPin(), id);
    }

    @Override
    public Result simulateActivation(Actor actor, Activation command) {
        require(actor != null && command != null, "INVALID_COMMAND", "Activation command required");
        Decision editorial = decision(command.editorialId());
        Decision rights = decision(command.rightsId());
        require(
                evidence.lockAdmins(actor.userId(), editorial.actorId(), rights.actorId()),
                "ADMIN_REQUIRED",
                "Publisher and reviewers must remain active admins");
        require(drafts.lockActiveAdmin(actor), "ADMIN_REQUIRED", "Active admin session required");
        require(
                evidence.lockDuty(actor.userId(), Duty.REHEARSAL)
                        && evidence.lockDuty(editorial.actorId(), Duty.EDITORIAL)
                        && evidence.lockDuty(rights.actorId(), Duty.RIGHTS),
                "DUTY_REQUIRED",
                "Current explicit duties required");
        var draft = lockAfterActor(command.draftId());
        String operation = command.action().name();
        var replay =
                replay(actor, draft.id(), command.requestId(), operation, command.payloadPin());
        if (replay.isPresent()) return replay.get();

        boolean rollback = command.action() == ActivationAction.SIMULATE_ROLLBACK;
        require(
                draft.version() == command.version() && draft.closed() == rollback,
                "STALE_DRAFT_VERSION",
                "Candidate draft version or lifecycle changed");
        Report report = latestReport(draft.id(), command.reportId());
        CandidateEvidence.requireCurrent(report, capture(draft));
        CandidateEvidence.requireApprovals(report, editorial, rights);
        require(
                !evidence.hasEdited(editorial.actorId(), draft.id())
                        && !evidence.hasEdited(rights.actorId(), draft.id()),
                "EDITOR_CANNOT_REVIEW",
                "Reviewers must not be draft editors");
        require(
                evidence.latestDecision(report.id(), Duty.EDITORIAL)
                                .map(Decision::id)
                                .filter(editorial.id()::equals)
                                .isPresent()
                        && evidence.latestDecision(report.id(), Duty.RIGHTS)
                                .map(Decision::id)
                                .filter(rights.id()::equals)
                                .isPresent(),
                "STALE_REVIEW",
                "A decision is no longer current");
        var existingSeal = evidence.seal(draft.id());
        var expectedSeal = new Seal(draft.id(), report.id(), editorial.id(), rights.id());
        UUID level = draft.dependency().levelId();
        long sequence =
                CandidateEvidence.nextActivation(
                        command, evidence.active(level), existingSeal.isPresent());
        if (rollback) {
            require(
                    existingSeal.filter(expectedSeal::equals).isPresent(),
                    "SEAL_MISMATCH",
                    "Rollback requires exact unchanged candidate seal");
        } else {
            evidence.insertSeal(actor.userId(), expectedSeal);
            require(
                    evidence.closeDraft(draft.id(), draft.version()),
                    "STALE_DRAFT_VERSION",
                    "Candidate close CAS failed");
        }
        UUID event = UUID.randomUUID();
        evidence.insertActivation(event, actor.userId(), level, command, sequence);
        drafts.audit(
                actor.userId(),
                draft.id(),
                "LEARNING_CANDIDATE_ACTIVATION",
                draft.version(),
                draft.version(),
                operation + "; synthetic simulation; distribution denied");
        return record(
                actor, draft.id(), command.requestId(), operation, command.payloadPin(), event);
    }

    private Report latestReport(UUID draftId, UUID reportId) {
        Report report = report(draftId, reportId);
        require(
                evidence.latestReportId(draftId).filter(report.id()::equals).isPresent(),
                "STALE_EVIDENCE",
                "Use the latest report for this draft");
        return report;
    }

    private AuthoringDraft.Snapshot lockDraft(Actor actor, UUID draftId) {
        require(
                actor != null && drafts.lockActiveAdmin(actor),
                "ADMIN_REQUIRED",
                "Active admin session required");
        return lockAfterActor(draftId);
    }

    private AuthoringDraft.Snapshot lockAfterActor(UUID id) {
        require(id != null, "DRAFT_REQUIRED", "Draft required");
        var initial = drafts.find(id, false).orElseThrow(() -> missing("DRAFT_NOT_FOUND"));
        require(
                drafts.lockCatalog(initial.dependency()),
                "CATALOG_PIN_STALE",
                "Catalog dependency stale");
        var locked = drafts.find(id, true).orElseThrow(() -> missing("DRAFT_NOT_FOUND"));
        require(
                locked.dependency().equals(initial.dependency()),
                "CATALOG_PIN_STALE",
                "Dependency changed");
        require(!drafts.isD1Draft(id), "DRAFT_NOT_FOUND", "Legacy candidate draft not found");
        return locked;
    }

    private static void requireOpenVersion(AuthoringDraft.Snapshot draft, long version) {
        require(
                !draft.closed() && draft.version() == version,
                "STALE_DRAFT_VERSION",
                "Draft is closed or stale");
    }

    private CandidateEvidence.Snapshot capture(AuthoringDraft.Snapshot draft) {
        return evidence.capture(draft, drafts.coverage(draft.id(), draft.dependency().releaseId()));
    }

    private Report report(UUID draftId, UUID reportId) {
        require(reportId != null, "REPORT_REQUIRED", "Report required");
        return evidence.report(draftId, reportId).orElseThrow(() -> missing("REPORT_NOT_FOUND"));
    }

    private Decision decision(UUID id) {
        return evidence.decision(id).orElseThrow(() -> missing("DECISION_NOT_FOUND"));
    }

    private Optional<Result> replay(
            Actor actor, UUID draft, UUID request, String operation, String pin) {
        return evidence.receipt(actor.userId(), draft, request)
                .map(
                        old -> {
                            require(
                                    old.operation().equals(operation)
                                            && old.payloadPin().equals(pin),
                                    "IDEMPOTENCY_CONFLICT",
                                    "Request already used for a different operation or payload");
                            return new Result(old.resultId(), true);
                        });
    }

    private Result record(
            Actor actor, UUID draft, UUID request, String operation, String pin, UUID id) {
        evidence.record(actor.userId(), draft, request, new Receipt(operation, pin, id));
        return new Result(id, false);
    }

    private static LearningValidationException missing(String code) {
        return new LearningValidationException(code, "Requested candidate evidence not found");
    }
}
