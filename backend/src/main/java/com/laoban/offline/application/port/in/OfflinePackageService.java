package com.laoban.offline.application.port.in;

import java.util.Map;
import java.util.UUID;

public interface OfflinePackageService {
    record Metadata(UUID packageId, UUID releaseId, String archiveSha256, long sizeBytes,
            Map<String,Object> manifest, String downloadPath) {}
    record Artifact(Metadata metadata, byte[] bytes) {}
    record Rights(UUID decisionId, UUID assetId, long assetRowVersion, boolean allowed) {}

    Rights decide(UUID actor, UUID asset, long expectedVersion, UUID expectedDecision,
            boolean allowed, String evidence);
    Metadata build(UUID actor, UUID release);
    Metadata current(UUID actor, UUID level);
    Artifact download(UUID actor, UUID packageId);
}
