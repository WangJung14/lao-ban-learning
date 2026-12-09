package com.laoban.offline.application.port.in;

import java.util.Map;
import java.util.UUID;

public interface OfflinePackageService {
    record Metadata(
            UUID packageId,
            UUID releaseId,
            String archiveSha256,
            long sizeBytes,
            Map<String, Object> manifest,
            String downloadPath) {}

    record Artifact(Metadata metadata, byte[] bytes) {}

    record Rights(UUID decisionId, UUID assetId, long assetRowVersion, boolean allowed) {}

    record RightsStatus(
            UUID assetId,
            long assetRowVersion,
            UUID decisionId,
            Long decisionAssetRowVersion,
            boolean allowed,
            boolean eligible) {}

    RightsStatus rights(UUID actor, UUID asset);

    Rights decide(
            UUID actor,
            UUID asset,
            long expectedVersion,
            UUID expectedDecision,
            boolean allowed,
            String evidence);

    Metadata build(UUID actor, UUID release);

    Metadata current(UUID actor, UUID level);

    Artifact download(UUID actor, UUID packageId);
}
