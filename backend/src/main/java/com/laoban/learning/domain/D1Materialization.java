package com.laoban.learning.domain;

import java.util.UUID;

public final class D1Materialization {
    private D1Materialization() {}

    public record Plan(D1Editorial.DraftPins pins, String definitions) {}

    public record Receipt(UUID id, int members, int edges) {}
}
