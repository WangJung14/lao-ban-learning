package com.laoban.offline.application.service;

import com.laoban.offline.application.port.in.OfflineCatalogRightsReader;
import com.laoban.offline.application.port.out.OfflinePackageRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class OfflineCatalogRightsReaderImpl implements OfflineCatalogRightsReader {
    private final OfflinePackageRepository repository;

    public OfflineCatalogRightsReaderImpl(OfflinePackageRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Optional<String> currentDigest(
            UUID releaseId,
            UUID levelId,
            String contentDigest,
            UUID textDecisionId,
            List<AssetPin> assets) {
        if (textDecisionId == null) return Optional.empty();
        return repository
                .policy(releaseId)
                .filter(
                        policy ->
                                releaseId.equals(policy.release().id())
                                        && levelId.equals(policy.release().level())
                                        && contentDigest.equals(policy.release().digest())
                                        && textDecisionId.equals(policy.release().textDecision())
                                        && assets.equals(
                                                policy.assets().stream()
                                                        .map(
                                                                a ->
                                                                        new AssetPin(
                                                                                a.id(),
                                                                                a.rowVersion(),
                                                                                a.format(),
                                                                                a.sha256(),
                                                                                a.size(),
                                                                                a.decision(),
                                                                                a.allowed()))
                                                        .toList()))
                .map(OfflinePackageRepository.Policy::rightsDigest);
    }
}
