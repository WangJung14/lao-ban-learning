package com.laoban.release.domain;

public final class ReleaseException extends RuntimeException {
    public enum Kind {
        INVALID,
        NOT_FOUND,
        CONFLICT,
        BLOCKED,
        UNAVAILABLE
    }

    private final Kind kind;

    public ReleaseException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
