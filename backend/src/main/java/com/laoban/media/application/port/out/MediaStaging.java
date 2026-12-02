package com.laoban.media.application.port.out;

import com.laoban.media.domain.StoredObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

public interface MediaStaging {
    void store(UUID upload, StoredObject object, byte[] bytes) throws IOException;
    InputStream open(UUID upload, StoredObject object) throws IOException;
    void discard(UUID upload, StoredObject object) throws IOException;
}
