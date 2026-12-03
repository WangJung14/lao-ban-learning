package com.laoban.media.domain;

public final class MediaException extends RuntimeException {
    public enum Kind { INVALID, NOT_FOUND, CONFLICT, TOO_LARGE, INVALID_BYTES, UNAVAILABLE }

    private final Kind kind;

    public MediaException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
