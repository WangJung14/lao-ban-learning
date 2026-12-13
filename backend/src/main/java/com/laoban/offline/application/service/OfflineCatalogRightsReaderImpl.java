package com.laoban.offline.application.service;

import com.laoban.offline.application.port.in.OfflineCatalogRightsReader;
import com.laoban.offline.application.port.out.OfflinePackageRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
            int assetCount) {
        if (textDecisionId == null) return Optional.empty();
        return repository
                .policy(releaseId)
                .filter(
                        policy ->
                                releaseId.equals(policy.release().id())
                                        && levelId.equals(policy.release().level())
                                        && contentDigest.equals(policy.release().digest())
                                        && textDecisionId.equals(policy.release().textDecision())
                                        && assetCount == policy.assets().size())
                .map(OfflinePackageRepository.Policy::rightsDigest);
    }
}
