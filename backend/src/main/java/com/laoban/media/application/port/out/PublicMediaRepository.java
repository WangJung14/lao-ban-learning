package com.laoban.media.application.port.out;

import com.laoban.media.domain.StorageKey;

import java.util.Optional;
import java.util.UUID;

public interface PublicMediaRepository {
    record ObjectRef(StorageKey key, long sizeBytes) {}

    Optional<ObjectRef> eligible(UUID assetId);
}
