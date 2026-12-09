package com.laoban.offline.application.port.out;

import com.laoban.offline.application.port.in.OfflinePackageService.Artifact;
import com.laoban.offline.application.port.in.OfflinePackageService.Metadata;
import com.laoban.offline.application.port.in.OfflinePackageService.Rights;
import com.laoban.offline.application.port.in.OfflinePackageService.RightsStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface OfflinePackageRepository {
    record Release(
            UUID id,
            UUID level,
            String version,
            String digest,
            long words,
            long characters,
            long links,
            UUID textDecision) {}

    record Asset(
            UUID id,
            long rowVersion,
            String format,
            String sha256,
            long size,
            UUID decision,
            boolean allowed) {}

    record Policy(Release release, List<Asset> assets, String rightsDigest) {}

    record Snapshot(Policy policy, Map<String, byte[]> entries) {}

    boolean activeUser(UUID actor);

    RightsStatus rights(UUID asset);

    Rights decide(
            UUID actor,
            UUID asset,
            long expectedVersion,
            UUID expectedDecision,
            boolean allowed,
            String evidence);

    Optional<UUID> activeRelease(UUID level);

    Optional<Policy> policy(UUID release);

    Snapshot snapshot(UUID release);

    Optional<Metadata> existing(UUID release, String rightsDigest);

    Optional<Metadata> metadata(UUID packageId);

    Optional<Artifact> artifact(UUID packageId);

    Metadata save(Policy policy, Metadata metadata, Instant created, byte[] archive);

    Optional<String> storedRights(UUID packageId);

    boolean discardCorrupt(UUID packageId, String rightsDigest, String archiveSha256);
}
