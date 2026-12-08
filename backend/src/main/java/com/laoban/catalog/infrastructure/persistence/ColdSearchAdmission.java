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

    <T> T execute(Supplier<T> work) {
        if (permits == null) return work.get();
        if (!permits.tryAcquire()) {
            metric("rejected");
            throw new CatalogException(
                    CatalogException.Kind.UNAVAILABLE, "Search temporarily busy");
        }
        try {
            metric("admitted");
            return work.get();
        } finally {
            permits.release();
        }
    }

    private static void metric(String outcome) {
        Metrics.counter("laoban.dictionary.sql.cold_admission", "outcome", outcome).increment();
    }
}
