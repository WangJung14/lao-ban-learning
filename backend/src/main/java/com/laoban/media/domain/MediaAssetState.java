package com.laoban.media.domain;

import java.util.Objects;

public record MediaAssetState(Status status, Review review, Rights rights) {

    public enum Status { READY, ARCHIVED }
    public enum Review { PENDING_REVIEW, APPROVED, REJECTED }
    public enum Rights { PENDING, CLEARED, RESTRICTED }

    public MediaAssetState {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(rights, "rights");
    }

    public static MediaAssetState pending() {
        return new MediaAssetState(Status.READY, Review.PENDING_REVIEW, Rights.PENDING);
    }

    public boolean linkable() {
        return status == Status.READY && review == Review.APPROVED && rights != Rights.RESTRICTED;
    }
}
