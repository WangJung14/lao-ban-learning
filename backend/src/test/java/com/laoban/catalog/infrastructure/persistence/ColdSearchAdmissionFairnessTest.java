package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.catalog.domain.CatalogException;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

class ColdSearchAdmissionFairnessTest {
    @Test
    void requiresBoundedWaitAndPreservesNonblockingInnerAdmission() {
        assertThatThrownBy(() -> new ColdSearchAdmission(2, 0, 0, true))
                .isInstanceOf(IllegalArgumentException.class);
        var admission = new ColdSearchAdmission(1, 500, 2, true);
        admission.execute(
                () -> {
                    Object key = new Object();
                    TransactionSynchronizationManager.bindResource(key, new Object());
                    try {
                        assertThatThrownBy(() -> admission.executeEarly(() -> true))
                                .isInstanceOf(CatalogException.class);
                        assertThatThrownBy(() -> admission.execute(() -> true))
                                .isInstanceOf(CatalogException.class);
                    } finally {
                        TransactionSynchronizationManager.unbindResource(key);
                    }
                    return true;
                });
        boolean reused = admission.executeEarly(() -> true);
        assertThat(reused).isTrue();
    }

    @Test
    void queuedRequestsAcquireInOrderAndQueueFullDoesNotLeak() throws Exception {
        var admission = new ColdSearchAdmission(1, 500, 2, true);
        var order = new CopyOnWriteArrayList<Integer>();
        var first = new FutureTask<>(() -> admission.executeEarly(() -> order.add(1)));
        var second = new FutureTask<>(() -> admission.executeEarly(() -> order.add(2)));
        var a = new Thread(first);
        var b = new Thread(second);
        try {
            admission.execute(
                    () -> {
                        a.start();
                        awaitWaiting(a);
                        b.start();
                        awaitWaiting(b);
                        assertThatThrownBy(() -> admission.executeEarly(() -> true))
                                .isInstanceOf(CatalogException.class);
                        assertThatThrownBy(() -> admission.execute(() -> true))
                                .isInstanceOf(CatalogException.class);
                        return true;
                    });
            assertThat(first.get(2, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(2, TimeUnit.SECONDS)).isTrue();
            assertThat(order).containsExactlyElementsOf(List.of(1, 2));
            boolean reused = admission.executeEarly(() -> true);
            assertThat(reused).isTrue();
        } finally {
            a.interrupt();
            b.interrupt();
            a.join(2000);
            b.join(2000);
        }
    }

    @Test
    void interruptedFairProbeDoesNotConsumePermit() {
        var admission = new ColdSearchAdmission(1, 500, 2, true);
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> admission.executeEarly(() -> true))
                    .isInstanceOf(CatalogException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        boolean reused = admission.executeEarly(() -> true);
        assertThat(reused).isTrue();
    }

    private static void awaitWaiting(Thread thread) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(200);
        while (thread.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(thread.getState()).isEqualTo(Thread.State.TIMED_WAITING);
    }
}
