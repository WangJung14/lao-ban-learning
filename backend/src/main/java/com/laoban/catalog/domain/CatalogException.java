package com.laoban.catalog.domain;

public final class CatalogException extends RuntimeException {
    public enum Kind {
        INVALID,
        NOT_FOUND,
        UNAVAILABLE
    }

    private final Kind kind;

    public CatalogException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
