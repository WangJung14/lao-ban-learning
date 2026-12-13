package com.laoban.offline.application.port.in;

import java.util.Optional;
import java.util.UUID;

/** Internal read contract for exact current catalog offline rights, not a distribution grant. */
public interface OfflineCatalogRightsReader {
    Optional<String> currentDigest(
            UUID releaseId, UUID levelId, String contentDigest, UUID textDecisionId, int assetCount);
}
