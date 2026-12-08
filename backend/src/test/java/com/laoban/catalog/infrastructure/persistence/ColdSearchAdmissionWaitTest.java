package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.catalog.domain.CatalogException;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

class ColdSearchAdmissionWaitTest {
    @Test
    void rejectsInvalidBounds() {
        assertThatThrownBy(() -> new ColdSearchAdmission(2, 501, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ColdSearchAdmission(2, 100, 17))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ColdSearchAdmission(0, 100, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ColdSearchAdmission(2, 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void timeoutAndInnerAdmissionDoNotLeakPermits() {
        var admission = new ColdSearchAdmission(1, 25, 1);
        admission.execute(
                () -> {
                    assertThatThrownBy(() -> admission.executeEarly(() -> true))
                            .isInstanceOf(CatalogException.class);
                    assertThatThrownBy(() -> admission.execute(() -> true))
                            .isInstanceOf(CatalogException.class);
                    return true;
                });
        boolean reused = admission.executeEarly(() -> true);
        assertThat(reused).isTrue();
    }

    @Test
    void waitingIsForbiddenWithBoundTransactionResource() {
        var admission = new ColdSearchAdmission(1, 500, 1);
        Object key = new Object();
        admission.execute(
                () -> {
                    TransactionSynchronizationManager.bindResource(key, new Object());
                    try {
                        Thread.currentThread().interrupt();
                        assertThatThrownBy(() -> admission.executeEarly(() -> true))
                                .isInstanceOf(CatalogException.class);
                        assertThat(Thread.currentThread().isInterrupted()).isTrue();
                    } finally {
                        Thread.interrupted();
                        TransactionSynchronizationManager.unbindResource(key);
                    }
                    return true;
                });
        boolean reused = admission.executeEarly(() -> true);
        assertThat(reused).isTrue();
    }

    @Test
    void waitingRequestCanAcquireAfterRelease() throws Exception {
        var admission = new ColdSearchAdmission(1, 500, 1);
        var started = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var future =
                    admission.execute(
                            () ->
                                    executor.submit(
                                            () -> {
                                                started.countDown();
                                                return admission.executeEarly(() -> true);
                                            }));
            assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(future.get(2, TimeUnit.SECONDS)).isTrue();
        }
        boolean reused = admission.executeEarly(() -> true);
        assertThat(reused).isTrue();
    }

    @Test
    void interruptedWaitDoesNotLeakQueueSlotOrPermit() {
        var admission = new ColdSearchAdmission(1, 100, 1);
        admission.execute(
                () -> {
                    Thread.currentThread().interrupt();
                    try {
                        assertThatThrownBy(() -> admission.executeEarly(() -> true))
                                .isInstanceOf(CatalogException.class);
                        assertThat(Thread.currentThread().isInterrupted()).isTrue();
                    } finally {
                        Thread.interrupted();
                    }
                    return true;
                });
        boolean reused = admission.executeEarly(() -> true);
        assertThat(reused).isTrue();
    }
}
