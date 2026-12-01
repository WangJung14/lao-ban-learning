package com.laoban.media.application.port.out;

import com.laoban.media.domain.StorageKey;
import com.laoban.media.domain.StoredObject;

import java.io.IOException;
import java.io.InputStream;

public interface MediaStorage {

    /**
     * Stores verified immutable bytes. The caller owns the input stream.
     */
    StoredObject store(StorageKey key, long expectedSize, InputStream content)
            throws IOException;

    /**
     * Opens a stored object. The caller must close the returned stream.
     */
    InputStream open(StorageKey key) throws IOException;

    boolean exists(StorageKey key) throws IOException;
}
