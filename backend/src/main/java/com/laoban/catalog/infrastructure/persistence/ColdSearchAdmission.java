package com.laoban.catalog.infrastructure.persistence;

import com.laoban.catalog.domain.CatalogException;

import io.micrometer.core.instrument.Metrics;

import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/** Opt-in, nonblocking admission for expensive SQL ranking/cache misses. */
final class ColdSearchAdmission {
    private final Semaphore permits;

    ColdSearchAdmission(int maximum) {
        if (maximum < 0 || maximum > 64) {
            throw new IllegalArgumentException("Invalid SQL cold search limit");
        }
        permits = maximum == 0 ? null : new Semaphore(maximum);
    }

    boolean enabled() {
        return permits != null;
    }

    <T> T execute(Supplier<T> work) {
        return execute(work, false);
    }

    <T> T executeEarly(Supplier<T> work) {
        return execute(work, true);
    }

    private <T> T execute(Supplier<T> work, boolean early) {
        if (permits == null) return work.get();
        if (!permits.tryAcquire()) {
            metric("rejected");
            if (early) metric("early_rejected");
            throw new CatalogException(
                    CatalogException.Kind.UNAVAILABLE, "Search temporarily busy");
        }
        try {
            metric("admitted");
            if (early) metric("early_admitted");
            return work.get();
        } finally {
            permits.release();
        }
    }

    private static void metric(String outcome) {
        Metrics.counter("laoban.dictionary.sql.cold_admission", "outcome", outcome).increment();
    }
}
