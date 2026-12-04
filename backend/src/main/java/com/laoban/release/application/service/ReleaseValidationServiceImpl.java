package com.laoban.release.application.service;

import com.laoban.audit.application.port.in.AuditService;
import com.laoban.release.application.port.in.ReleaseValidationService;
import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.application.port.out.ReleaseValidationRepository;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation;
import com.laoban.release.domain.ReleaseValidation.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class ReleaseValidationServiceImpl implements ReleaseValidationService {
    private final AuditService audit;
    private final ReleaseValidationRepository repository;
    private final ReleaseMediaIntegrity integrity;

    public ReleaseValidationServiceImpl(
            AuditService audit,
            ReleaseValidationRepository repository,
            ReleaseMediaIntegrity integrity) {
        this.audit = audit;
        this.repository = repository;
        this.integrity = integrity;
    }

    @Override
    // Active-admin check takes a FOR SHARE lock. No application data is written.
    @Transactional(isolation = Isolation.REPEATABLE_READ, timeout = 120)
    public Report validate(UUID actor, UUID level, Request request) {
        audit.requireAdmin(actor);
        if (request == null || request.draftId() == null || request.expectedDraftVersion() <= 0)
            throw new ReleaseException(ReleaseException.Kind.INVALID, "Invalid validation request");
        var draft =
                repository
                        .draft(level, request.draftId())
                        .orElseThrow(
                                () ->
                                        new ReleaseException(
                                                ReleaseException.Kind.NOT_FOUND,
                                                "Managed draft not found"));
        if (draft.version() != request.expectedDraftVersion()
                || !Objects.equals(draft.activeReleaseId(), request.expectedActiveReleaseId()))
            throw new ReleaseException(
                    ReleaseException.Kind.CONFLICT, "Draft or active release changed");
        var candidate = repository.candidate(draft);
        var rights =
                repository
                        .rights(draft.id(), ReleaseValidation.digest(candidate.canonicalContent()))
                        .orElse(null);
        Set<UUID> invalid = new HashSet<>();
        // Verify each distinct object once, without assuming same hash means same asset rights.
        Map<String, Boolean> checks = new HashMap<>();
        for (var asset : candidate.assets()) {
            String key = asset.format() + ":" + asset.sha256() + ":" + asset.sizeBytes();
            if (!checks.computeIfAbsent(key, ignored -> integrity.verify(asset)))
                invalid.add(asset.id());
        }
        return ReleaseValidation.evaluate(candidate, rights, invalid);
    }
}
