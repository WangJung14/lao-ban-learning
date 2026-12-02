package com.laoban.media.domain;

public enum MediaUploadStatus {
    INITIATED,
    UPLOADED,
    COMPLETED,
    FAILED,
    EXPIRED;

    public boolean terminal() {
        return this == COMPLETED || this == FAILED || this == EXPIRED;
    }

    public boolean canTransitionTo(MediaUploadStatus next) {
        return switch (this) {
            case INITIATED -> next == UPLOADED || next == FAILED || next == EXPIRED;
            case UPLOADED -> next == COMPLETED || next == FAILED || next == EXPIRED;
            case COMPLETED, FAILED, EXPIRED -> false;
        };
    }
}
