package com.laoban.offline.domain;

public final class OfflinePackageException extends RuntimeException {
    public enum Kind {
        NOT_FOUND,
        INVALID,
        CONFLICT,
        UNAVAILABLE,
        FORBIDDEN
    }

    private final Kind kind;

    public OfflinePackageException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
