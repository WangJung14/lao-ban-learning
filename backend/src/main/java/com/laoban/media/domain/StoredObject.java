package com.laoban.media.domain;

public record StoredObject(StorageKey key, long sizeBytes) {

    public StoredObject {
        if (key == null || sizeBytes <= 0 || sizeBytes > key.format().maxBytes()) {
            throw new IllegalArgumentException("Invalid stored object metadata");
        }
    }
}
