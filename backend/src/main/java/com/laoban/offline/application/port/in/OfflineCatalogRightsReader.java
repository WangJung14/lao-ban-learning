package com.laoban.offline.application.port.in;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Internal read contract for exact current catalog offline rights, not a distribution grant. */
public interface OfflineCatalogRightsReader {
    record AssetPin(
            UUID id,
            long rowVersion,
            String format,
            String sha256,
            long size,
            UUID decision,
            boolean allowed) {}

    Optional<String> currentDigest(
            UUID releaseId,
            UUID levelId,
            String contentDigest,
            UUID textDecisionId,
            List<AssetPin> assets);
}
