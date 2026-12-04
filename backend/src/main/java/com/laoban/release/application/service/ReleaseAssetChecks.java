package com.laoban.release.application.service;

import com.laoban.release.application.port.out.ReleaseMediaIntegrity;
import com.laoban.release.domain.ReleaseValidation.Candidate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Request-local byte verification. Rights remain per asset, never per object. */
final class ReleaseAssetChecks {
    private ReleaseAssetChecks() {}

    private record ObjectKey(String format, String sha256, long sizeBytes) {}

    static Set<UUID> invalidAssets(Candidate candidate, ReleaseMediaIntegrity integrity) {
        Map<ObjectKey, Boolean> verified = new HashMap<>();
        Set<UUID> invalid = new HashSet<>();
        for (var asset : candidate.assets()) {
            var key = new ObjectKey(asset.format(), asset.sha256(), asset.sizeBytes());
            if (!verified.computeIfAbsent(key, ignored -> integrity.verify(asset))) {
                invalid.add(asset.id());
            }
        }
        return invalid;
    }
}
