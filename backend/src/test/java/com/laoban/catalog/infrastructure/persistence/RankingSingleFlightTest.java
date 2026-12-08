package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.catalog.domain.CatalogSearch;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

class RankingSingleFlightTest {
    private final CatalogSearch window = new CatalogSearch("common", null, null, 0, 100);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @BeforeEach
    void registerMetrics() {
        Metrics.addRegistry(registry);
    }

    @AfterEach
    void removeMetrics() {
        Metrics.removeRegistry(registry);
        registry.close();
    }

    @Test
    void followerRunsOwnWorkAfterLeaderCompletes() throws Exception {
        var flight = new RankingSingleFlight();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        double followers = count("follower");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var leader =
                    executor.submit(
                            () ->
                                    flight.execute(
                                            window,
                                            "ALL",
                                            () -> {
                                                entered.countDown();
                                                await(release);
                                                return "leader";
                                            }));
            try {
                assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
                var follower = executor.submit(() -> flight.execute(window, "ALL", () -> "own"));
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300);
                while (count("follower") == followers && System.nanoTime() < deadline) {
                    Thread.sleep(1);
                }
                assertThat(count("follower")).isGreaterThan(followers);
                assertThat(follower.isDone()).isFalse();
                release.countDown();
                assertThat(leader.get(2, TimeUnit.SECONDS)).isEqualTo("leader");
                assertThat(follower.get(2, TimeUnit.SECONDS)).isEqualTo("own");
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void timeoutRunsIndependentWorkWithoutHoldingLeaderResource() throws Exception {
        var flight = new RankingSingleFlight();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        double timeouts = count("timeout");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var leader =
                    executor.submit(
                            () ->
                                    flight.execute(
                                            window,
                                            "ALL",
                                            () -> {
                                                entered.countDown();
                                                await(release);
                                                return "leader";
                                            }));
            try {
                assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
                var follower = executor.submit(() -> flight.execute(window, "ALL", () -> "own"));
                assertThat(follower.get(2, TimeUnit.SECONDS)).isEqualTo("own");
                assertThat(count("timeout")).isEqualTo(timeouts + 1);
                assertThat(leader.isDone()).isFalse();
            } finally {
                release.countDown();
            }
            assertThat(leader.get(2, TimeUnit.SECONDS)).isEqualTo("leader");
        }
    }

    @Test
    void failureReleasesKeyAndDoesNotShareException() {
        var flight = new RankingSingleFlight();
        assertThatThrownBy(
                        () ->
                                flight.execute(
                                        window,
                                        "ALL",
                                        () -> {
                                            throw new IllegalStateException("leader failed");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        String result = flight.execute(window, "ALL", () -> "independent");
        assertThat(result).isEqualTo("independent");
    }

    @Test
    void boundResourceBypassesCoordination() {
        var flight = new RankingSingleFlight();
        double leaders = count("leader");
        Object key = new Object();
        TransactionSynchronizationManager.bindResource(key, new Object());
        try {
            String result = flight.execute(window, "ALL", () -> "independent");
            assertThat(result).isEqualTo("independent");
            assertThat(count("leader")).isEqualTo(leaders);
        } finally {
            TransactionSynchronizationManager.unbindResource(key);
        }
    }

    private double count(String outcome) {
        return registry.counter("laoban.dictionary.sql.single_flight", "outcome", outcome).count();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(3, TimeUnit.SECONDS)) throw new AssertionError("test latch timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
