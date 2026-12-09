package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.catalog.domain.CatalogException;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

class ColdSearchAdmissionTest {
    @Test
    void rejectsWithoutRunningWorkAndReleasesAfterSuccessOrFailure() throws Exception {
        var admission = new ColdSearchAdmission(1);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first =
                    executor.submit(
                            () ->
                                    admission.execute(
                                            () -> {
                                                started.countDown();
                                                try {
                                                    if (!release.await(5, TimeUnit.SECONDS))
                                                        throw new IllegalStateException("Timeout");
                                                } catch (InterruptedException e) {
                                                    Thread.currentThread().interrupt();
                                                    throw new IllegalStateException(e);
                                                }
                                                return 7;
                                            }));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(
                                () ->
                                        admission.execute(
                                                () -> {
                                                    throw new AssertionError("Work must not run");
                                                }))
                        .isInstanceOfSatisfying(
                                CatalogException.class,
                                e ->
                                        assertThat(e.kind())
                                                .isEqualTo(CatalogException.Kind.UNAVAILABLE));
            } finally {
                release.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(7);
        }
        assertThatThrownBy(
                        () ->
                                admission.execute(
                                        () -> {
                                            throw new IllegalStateException("SQL failed");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(admission.execute(() -> 9)).isEqualTo(9);
    }

    @Test
    void disabledPolicyAndInvalidConfiguration() {
        var disabled = new ColdSearchAdmission(0);
        assertThat(disabled.execute(() -> disabled.execute(() -> 1))).isEqualTo(1);
        assertThatThrownBy(() -> new ColdSearchAdmission(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ColdSearchAdmission(65))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
