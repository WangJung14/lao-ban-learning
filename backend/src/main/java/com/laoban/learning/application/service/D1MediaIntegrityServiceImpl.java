package com.laoban.learning.application.service;

import static com.laoban.learning.domain.AuthoringDraft.require;

import com.laoban.learning.application.port.in.D1MediaIntegrityService;
import com.laoban.learning.application.port.out.D1MediaEvidenceRepository;
import com.laoban.learning.application.port.out.LearningAuthoringDraftRepository;
import com.laoban.learning.domain.AuthoringDraft.Actor;
import com.laoban.learning.domain.D1MediaEvidence;
import com.laoban.learning.domain.LearningValidationException;
import com.laoban.media.application.port.in.MediaObjectIntegrityService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.UUID;

@Service
@Profile("test")
@ConditionalOnProperty(name = "learning.authoring.d1.enabled", havingValue = "true")
public class D1MediaIntegrityServiceImpl implements D1MediaIntegrityService {
    private static final long MAX_CHECK_BYTES = 32L * 1024 * 1024;
    private final LearningAuthoringDraftRepository drafts;
    private final D1MediaEvidenceRepository evidence;
    private final MediaObjectIntegrityService media;
    private final TransactionTemplate tx;

    public D1MediaIntegrityServiceImpl(
            LearningAuthoringDraftRepository drafts,
            D1MediaEvidenceRepository evidence,
            MediaObjectIntegrityService media,
            PlatformTransactionManager manager) {
        this.drafts = drafts;
        this.evidence = evidence;
        this.media = media;
        this.tx = new TransactionTemplate(manager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setTimeout(30);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public D1MediaEvidence.Result check(Actor actor, UUID draftId, long version) {
        return checkState(actor, draftId, version, false);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public D1MediaEvidence.Result checkHistorical(Actor actor, UUID draftId, long version) {
        return checkState(actor, draftId, version, true);
    }

    private D1MediaEvidence.Result checkState(
            Actor actor, UUID draftId, long version, boolean historical) {
        var before = capture(actor, draftId, version, historical);
        // Explicit transaction boundary: no database connection/row lock is held during file I/O.
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Media byte verification cannot run in a transaction");
        var issues = new ArrayList<D1MediaEvidence.Issue>();
        long total = 0, bytes = 0, checked = 0;
        if (before.textDecisionId() == null) {
            total++;
            add(issues, "CATALOG_RIGHTS_UNAVAILABLE", null);
        }
        if (before.catalogRightsDigest() == null) {
            total++;
            add(issues, "CATALOG_OFFLINE_POLICY_UNAVAILABLE", null);
        }
        if (before.missingWordAudio() > 0) {
            total++;
            add(issues, "DEFAULT_AUDIO_MISSING", null);
        }
        if (before.missingCharacterStroke() > 0) {
            total++;
            add(issues, "STROKE_MISSING", null);
        }
        if (before.assets().isEmpty()) {
            total++;
            add(issues, "MEDIA_EMPTY", null);
        }
        for (var asset : before.assets()) {
            if (!asset.allowed() || asset.offlineDecisionId() == null) {
                total++;
                add(issues, "MEDIA_RIGHTS_UNAVAILABLE", asset.id());
            }
            require(
                    asset.sizeBytes() > 0 && asset.sizeBytes() <= MAX_CHECK_BYTES - bytes,
                    "PAYLOAD_TOO_LARGE",
                    "Candidate verification byte budget exceeded");
            bytes += asset.sizeBytes();
            var result = media.verify(asset.format(), asset.sha256(), asset.sizeBytes());
            checked++;
            if (result != MediaObjectIntegrityService.Result.MATCH) {
                total++;
                add(
                        issues,
                        result == MediaObjectIntegrityService.Result.MISMATCH
                                ? "MEDIA_BYTES_MISMATCH"
                                : "MEDIA_STORAGE_UNAVAILABLE",
                        asset.id());
            }
        }
        var after = capture(actor, draftId, version, historical);
        require(
                before.equals(after),
                "STALE_EVIDENCE",
                "Catalog or rights changed during media verification");
        return new D1MediaEvidence.Result(
                draftId, version, checked, bytes, total, issues, total > issues.size(), after);
    }

    private D1MediaEvidence.Snapshot capture(
            Actor actor, UUID draftId, long version, boolean historical) {
        return tx.execute(
                status -> {
                    require(
                            actor != null && drafts.lockActiveAdmin(actor),
                            "ADMIN_REQUIRED",
                            "Active admin session required");
                    var initial =
                            drafts.find(draftId, false)
                                    .orElseThrow(
                                            () ->
                                                    new LearningValidationException(
                                                            "DRAFT_NOT_FOUND", "Draft not found"));
                    require(
                            drafts.lockCatalog(initial.dependency()),
                            "CATALOG_PIN_STALE",
                            "Catalog dependency stale");
                    var draft =
                            drafts.find(draftId, true)
                                    .orElseThrow(
                                            () ->
                                                    new LearningValidationException(
                                                            "DRAFT_NOT_FOUND", "Draft not found"));
                    require(
                            drafts.isD1Draft(draftId)
                                    && draft.closed() == historical
                                    && draft.version() == version,
                            "STALE_DRAFT_VERSION",
                            "D1 draft changed");
                    return evidence.capture(draft);
                });
    }

    private static void add(ArrayList<D1MediaEvidence.Issue> issues, String code, UUID asset) {
        if (issues.size() < 100) issues.add(new D1MediaEvidence.Issue(code, asset));
    }
}
