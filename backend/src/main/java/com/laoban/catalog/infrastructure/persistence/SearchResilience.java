package com.laoban.catalog.infrastructure.persistence;

import java.time.Duration;
import java.util.function.LongSupplier;

/** Per-instance nonblocking bulkhead and consecutive-failure circuit, with fenced probe results. */
final class SearchResilience {
    record Permit(long epoch, boolean probe) {}

    private final int maximum;
    private final int threshold;
    private final long cooldown;
    private final LongSupplier clock;
    private int inFlight;
    private int failures;
    private long epoch;
    private long openedAt;
    private boolean open;
    private boolean probing;

    SearchResilience(int maximum, int threshold, Duration cooldown, LongSupplier clock) {
        if (maximum < 1 || threshold < 1 || cooldown.isZero() || cooldown.isNegative())
            throw new IllegalArgumentException("Invalid search resilience policy");
        this.maximum = maximum;
        this.threshold = threshold;
        this.cooldown = cooldown.toNanos();
        this.clock = clock;
    }

    synchronized Permit acquire() {
        if (inFlight >= maximum) return null;
        if (open) {
            if (probing || clock.getAsLong() - openedAt < cooldown) return null;
            probing = true;
            inFlight++;
            return new Permit(epoch, true);
        }
        inFlight++;
        return new Permit(epoch, false);
    }

    /**
     * Neutral completion does not count authorization drift or caller cancellation as ES failure.
     */
    synchronized void finish(Permit permit, Boolean success) {
        inFlight--;
        if (permit.epoch() != epoch) return;
        if (permit.probe()) {
            probing = false;
            if (Boolean.TRUE.equals(success)) {
                open = false;
                failures = 0;
                epoch++;
            } else {
                openedAt = clock.getAsLong();
                epoch++;
            }
        } else if (Boolean.TRUE.equals(success)) {
            failures = 0;
        } else if (Boolean.FALSE.equals(success) && ++failures >= threshold) {
            open = true;
            openedAt = clock.getAsLong();
            epoch++;
        }
    }
}
