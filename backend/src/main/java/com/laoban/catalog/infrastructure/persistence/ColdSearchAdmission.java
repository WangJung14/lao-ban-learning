package com.laoban.catalog.infrastructure.persistence;

import com.laoban.catalog.domain.CatalogException;

import io.micrometer.core.instrument.Metrics;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Opt-in admission for expensive SQL ranking/cache misses. */
final class ColdSearchAdmission {
    private final Semaphore permits;
    private final Semaphore waiters;
    private final int waitMillis;
    private final boolean fair;

    ColdSearchAdmission(int maximum) {
        this(maximum, 0, 0);
    }

    ColdSearchAdmission(int maximum, int waitMillis, int maxWaiters) {
        this(maximum, waitMillis, maxWaiters, false);
    }

    ColdSearchAdmission(int maximum, int waitMillis, int maxWaiters, boolean fair) {
        if ((fair && waitMillis == 0)
                || maximum < 0
                || maximum > 64
                || waitMillis < 0
                || waitMillis > 500
                || maxWaiters < 0
                || maxWaiters > 16
                || (waitMillis > 0 && (maximum == 0 || maxWaiters == 0))
                || (waitMillis == 0 && maxWaiters != 0)) {
            throw new IllegalArgumentException("Invalid SQL cold search admission policy");
        }
        this.permits = maximum == 0 ? null : new Semaphore(maximum, fair);
        this.waiters = maxWaiters == 0 ? null : new Semaphore(maxWaiters);
        this.waitMillis = waitMillis;
        this.fair = fair;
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

    private boolean acquire(boolean early) {
        if (fair) {
            metric("fair_attempt");
            if (permits.hasQueuedThreads()) metric("fair_observed_queue");
            try {
                // Untimed tryAcquire ignores a fair semaphore's queue.
                // Zero-time timed acquisition respects queued predecessors without waiting.
                if (permits.tryAcquire(0, TimeUnit.NANOSECONDS)) return true;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                metric("fair_interrupted");
                return false;
            }
        } else if (permits.tryAcquire()) {
            return true;
        }
        if (!early
                || waiters == null
                || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.getResourceMap().isEmpty()) return false;
        if (!waiters.tryAcquire()) {
            metric("queue_full");
            return false;
        }
        try {
            metric("queued");
            boolean acquired = permits.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
            metric(acquired ? "queue_admitted" : "queue_timeout");
            return acquired;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            metric("queue_interrupted");
            return false;
        } finally {
            waiters.release();
        }
    }

    private <T> T execute(Supplier<T> work, boolean early) {
        if (permits == null) return work.get();
        if (!acquire(early)) {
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
