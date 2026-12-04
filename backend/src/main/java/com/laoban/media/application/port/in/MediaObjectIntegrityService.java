package com.laoban.media.application.port.in;

/** Read-only byte verification. Does not grant rights or authorize media distribution. */
public interface MediaObjectIntegrityService {
    enum Result {
        MATCH,
        MISMATCH,
        UNAVAILABLE
    }

    Result verify(String format, String sha256, long sizeBytes);
}
