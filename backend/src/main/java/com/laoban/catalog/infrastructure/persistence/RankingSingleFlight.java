package com.laoban.catalog.infrastructure.persistence;

import com.laoban.catalog.domain.CatalogSearch;

import io.micrometer.core.instrument.Metrics;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Scheduling only: no result, exception, authorization or JDBC resource is shared. */
final class RankingSingleFlight {
    private static final int MAX_KEYS = 64;
    private static final int MAX_WAITERS = 16;
    private static final int WAIT_MS = 500;

    private record Key(CatalogSearch window, String type) {}

    private final Map<Key, CountDownLatch> active = new HashMap<>();
    private int waiters;

    <T> T execute(CatalogSearch window, String type, Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.getResourceMap().isEmpty()) {
            return work.get();
        }
        Key key = new Key(window, type);
        CountDownLatch flight;
        boolean leader;
        synchronized (this) {
            flight = active.get(key);
            leader = flight == null;
            if (leader && active.size() < MAX_KEYS) {
                flight = new CountDownLatch(1);
                active.put(key, flight);
            } else if (leader || waiters >= MAX_WAITERS) {
                flight = null;
            } else {
                waiters++;
            }
        }
        if (flight == null) {
            metric("bypass");
            return work.get();
        }
        if (leader) {
            metric("leader");
            try {
                return work.get();
            } finally {
                synchronized (this) {
                    active.remove(key, flight);
                    flight.countDown();
                }
            }
        }
        try {
            metric("follower");
            metric(flight.await(WAIT_MS, TimeUnit.MILLISECONDS) ? "released" : "timeout");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            metric("interrupted");
            throw new com.laoban.catalog.domain.CatalogException(
                    com.laoban.catalog.domain.CatalogException.Kind.UNAVAILABLE,
                    "Search temporarily busy");
        } finally {
            synchronized (this) {
                waiters--;
            }
        }
        // Always enter the ordinary admission + live authorization path independently.
        return work.get();
    }

    private static void metric(String outcome) {
        Metrics.counter("laoban.dictionary.sql.single_flight", "outcome", outcome).increment();
    }
}
