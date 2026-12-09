package com.laoban.release.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.release.application.port.in.ReleaseCommandService;
import com.laoban.release.application.port.out.ReleaseCommandRepository;
import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.application.port.out.ReleaseSearchProjection;
import com.laoban.release.application.port.out.ReleaseValidationRepository;
import com.laoban.release.domain.ReleaseCommands.AdminRelease;
import com.laoban.release.domain.ReleaseCommands.Decision;
import com.laoban.release.domain.ReleaseCommands.Page;
import com.laoban.release.domain.ReleaseCommands.PublicRelease;
import com.laoban.release.domain.ReleaseCommands.Publish;
import com.laoban.release.domain.ReleaseCommands.Result;
import com.laoban.release.domain.ReleaseCommands.Rollback;
import com.laoban.release.domain.ReleaseCommands.TextRights;
import com.laoban.release.domain.ReleaseCommands.VersionLabel;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation;
import com.laoban.release.domain.ReleaseValidation.Draft;
import com.laoban.release.domain.ReleaseValidation.Report;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ReleaseCommandServiceImpl implements ReleaseCommandService {
    private final AuditService audit;
    private final ReleaseCommandRepository commands;
    private final ReleaseValidationRepository validation;
    private final ReleaseMediaIntegrity integrity;
    private final ReleaseSearchProjection searchProjection;

    public ReleaseCommandServiceImpl(
            AuditService audit,
            ReleaseCommandRepository commands,
            ReleaseValidationRepository validation,
            ReleaseMediaIntegrity integrity,
            ReleaseSearchProjection searchProjection) {
        this.audit = audit;
        this.commands = commands;
        this.validation = validation;
        this.integrity = integrity;
        this.searchProjection = searchProjection;
    }

    private static ReleaseException error(ReleaseException.Kind kind, String message) {
        return new ReleaseException(kind, message);
    }

    private AdminRelease find(UUID id) {
        return commands.get(id)
                .orElseThrow(() -> error(ReleaseException.Kind.NOT_FOUND, "Release not found"));
    }

    private void lockLevel(UUID level) {
        if (!commands.lockLevel(level)) {
            throw error(ReleaseException.Kind.NOT_FOUND, "Level not found");
        }
    }

    private void lockRelease(UUID level, UUID release) {
        if (!commands.lockRelease(level, release)) {
            throw error(ReleaseException.Kind.CONFLICT, "Release does not belong to the level");
        }
    }

    private UUID expectedActive(UUID level, UUID expected) {
        UUID active = commands.active(level).orElse(null);
        if (!Objects.equals(active, expected)) {
            throw error(ReleaseException.Kind.CONFLICT, "Active release changed");
        }
        return active;
    }

    private static String text(String value, int max) {
        if (value == null
                || value.isBlank()
                || value.length() > max
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw error(ReleaseException.Kind.INVALID, "Invalid release decision text");
        }
        return value.strip();
    }

    private static void digest(String value) {
        if (value == null || !value.matches("[a-f0-9]{64}")) {
            throw error(ReleaseException.Kind.INVALID, "Invalid digest");
        }
    }

    private Report check(Draft draft, boolean sealed) {
        commands.lockAssets(draft.id());
        var candidate = sealed ? validation.sealedCandidate(draft) : validation.candidate(draft);
        var rights =
                validation
                        .rights(draft.id(), ReleaseValidation.digest(candidate.canonicalContent()))
                        .orElse(null);
        return ReleaseValidation.evaluate(
                candidate, rights, ReleaseAssetChecks.invalidAssets(candidate, integrity));
    }

    private Draft draft(UUID level, UUID id, long version) {
        var d =
                validation
                        .draft(level, id)
                        .orElseThrow(
                                () ->
                                        error(
                                                ReleaseException.Kind.CONFLICT,
                                                "Managed draft changed or closed"));
        if (d.version() != version) {
            throw error(ReleaseException.Kind.CONFLICT, "Draft version changed");
        }
        return d;
    }

    private static boolean openDraft(AdminRelease release) {
        return "MANAGED".equals(release.kind())
                && "DRAFT".equals(release.status())
                && release.draftVersion() != null;
    }

    private AdminRelease enrich(AdminRelease release) {
        if (!openDraft(release)) {
            // Sealed rights are loaded with the release's digest in the repository query.
            return release;
        }
        String digest = validation.draftContentDigest(release.id());
        var decision = validation.rights(release.id(), digest).orElse(null);
        return new AdminRelease(
                release.id(),
                release.levelId(),
                release.version(),
                release.status(),
                release.kind(),
                digest,
                release.draftVersion(),
                release.sealedAt(),
                release.counts(),
                decision == null ? "PENDING" : decision.status(),
                decision == null ? null : decision.id(),
                decision != null && decision.offlineAllowed());
    }

    @Override
    @Transactional
    public AdminRelease label(UUID actor, UUID release, VersionLabel request) {
        audit.requireAdmin(actor);
        String version = text(request.version(), 80);
        String reason = text(request.reason(), 500);
        if (!ReleaseValidation.validVersionLabel(version)) {
            throw error(ReleaseException.Kind.INVALID, "Invalid release version label");
        }
        var before = find(release);
        lockLevel(before.levelId());
        lockRelease(before.levelId(), release);
        before = find(release);
        draft(before.levelId(), release, request.expectedDraftVersion());
        if (before.version().equals(version)) {
            return enrich(before);
        }
        commands.label(release, version);
        var after = enrich(find(release));
        audit.record(
                actor,
                "RELEASE_VERSION_LABELED",
                "RELEASE",
                release,
                before.version(),
                after.version(),
                reason);
        return after;
    }

    @Override
    @Transactional
    public Decision rights(UUID actor, UUID release, TextRights request) {
        audit.requireAdmin(actor);
        digest(request.contentDigest());
        String reason = text(request.reason(), 500);
        String evidence = text(request.evidenceReference(), 2000);
        if (!Set.of("CLEARED", "RESTRICTED").contains(request.status())
                || ("RESTRICTED".equals(request.status()) && request.offlineAllowed())) {
            throw error(ReleaseException.Kind.INVALID, "Invalid rights decision");
        }
        var before = find(release);
        lockLevel(before.levelId());
        lockRelease(before.levelId(), release);
        before = find(release);
        String actual;
        if ("DRAFT".equals(before.status())) {
            if (request.expectedDraftVersion() == null) {
                throw error(ReleaseException.Kind.INVALID, "Draft version required");
            }
            var d = draft(before.levelId(), release, request.expectedDraftVersion());
            actual = ReleaseValidation.digest(validation.candidate(d).canonicalContent());
        } else {
            if (!"MANAGED".equals(before.kind())
                    || before.contentDigest() == null
                    || request.expectedDraftVersion() != null) {
                throw error(ReleaseException.Kind.CONFLICT, "Managed sealed release required");
            }
            actual = before.contentDigest();
        }
        if (!actual.equals(request.contentDigest())) {
            throw error(ReleaseException.Kind.CONFLICT, "Content digest changed");
        }
        var last = validation.rights(release, actual).orElse(null);
        if (!Objects.equals(last == null ? null : last.id(), request.expectedDecisionId())) {
            throw error(ReleaseException.Kind.CONFLICT, "Rights decision changed");
        }
        var decision =
                commands.appendRights(
                        actor,
                        release,
                        new TextRights(
                                actual,
                                request.expectedDraftVersion(),
                                request.expectedDecisionId(),
                                request.status(),
                                request.offlineAllowed(),
                                evidence,
                                reason));
        audit.record(
                actor, "RELEASE_TEXT_RIGHTS_DECIDED", "RELEASE", release, last, decision, reason);
        return decision;
    }

    @Override
    @Transactional(timeout = 120)
    public Result publish(UUID actor, UUID level, Publish request) {
        audit.requireAdmin(actor);
        digest(request.validationDigest());
        String reason = text(request.reason(), 500);
        lockLevel(level);
        UUID prior = expectedActive(level, request.expectedActiveReleaseId());
        if (prior != null) {
            lockRelease(level, prior);
            var previous = find(prior);
            if (!"MANAGED".equals(previous.kind()) || previous.contentDigest() == null) {
                throw error(
                        ReleaseException.Kind.CONFLICT,
                        "Legacy release requires explicit migration review");
            }
        }
        lockRelease(level, request.draftId());
        var d = draft(level, request.draftId(), request.expectedDraftVersion());
        var report = check(d, false);
        if (!report.validationDigest().equals(request.validationDigest())) {
            throw error(ReleaseException.Kind.CONFLICT, "Validation evidence changed");
        }
        if (!report.valid()) {
            throw error(ReleaseException.Kind.BLOCKED, "Publication validation blocked");
        }
        commands.seal(actor, d.id(), report);
        searchProjection.build(d.id());
        commands.switchActive(level, prior, d.id());
        var result = result(find(d.id()), prior);
        audit.record(actor, "RELEASE_PUBLISHED", "RELEASE", d.id(), prior, result, reason);
        return result;
    }

    @Override
    @Transactional(timeout = 120)
    public Result rollback(UUID actor, UUID level, Rollback request) {
        audit.requireAdmin(actor);
        String reason = text(request.reason(), 500);
        lockLevel(level);
        UUID prior = expectedActive(level, request.expectedActiveReleaseId());
        if (prior == null || prior.equals(request.targetReleaseId())) {
            throw error(ReleaseException.Kind.CONFLICT, "Invalid rollback target");
        }
        lockRelease(level, prior);
        lockRelease(level, request.targetReleaseId());
        var target = find(request.targetReleaseId());
        if (!level.equals(target.levelId())
                || !"RETIRED".equals(target.status())
                || !"MANAGED".equals(target.kind())
                || target.contentDigest() == null) {
            throw error(ReleaseException.Kind.CONFLICT, "Retired managed release required");
        }
        var d =
                commands.historic(level, target.id())
                        .orElseThrow(
                                () ->
                                        error(
                                                ReleaseException.Kind.CONFLICT,
                                                "Historical draft unavailable"));
        var report = check(d, true);
        if (!report.valid() || !target.contentDigest().equals(report.contentDigest())) {
            throw error(ReleaseException.Kind.BLOCKED, "Rollback validation blocked");
        }
        commands.switchActive(level, prior, target.id());
        var result = result(find(target.id()), prior);
        audit.record(actor, "RELEASE_ROLLED_BACK", "RELEASE", target.id(), prior, result, reason);
        return result;
    }

    private static Result result(AdminRelease release, UUID prior) {
        return new Result(
                new PublicRelease(
                        release.id(),
                        release.levelId(),
                        release.version(),
                        release.contentDigest(),
                        1,
                        release.counts()),
                prior);
    }

    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public AdminRelease get(UUID actor, UUID release) {
        audit.requireAdmin(actor);
        return enrich(find(release));
    }

    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Page list(UUID actor, UUID level, int page, int size) {
        audit.requireAdmin(actor);
        if (page < 0 || page > 10000 || size < 1 || size > 100) {
            throw error(ReleaseException.Kind.INVALID, "Invalid pagination");
        }
        var result = commands.list(level, page, size);
        var items = new ArrayList<>(result.items());
        // The database permits at most one open managed draft per level.
        for (int index = 0; index < items.size(); index++) {
            if (openDraft(items.get(index))) {
                items.set(index, enrich(items.get(index)));
                break;
            }
        }
        return new Page(
                List.copyOf(items),
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages());
    }
}
