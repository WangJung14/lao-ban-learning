package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.catalog.domain.CatalogException;
import com.laoban.catalog.domain.CatalogSearch;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class EarlySqlAdmissionTest {
    private final CatalogSearch global = new CatalogSearch("common", null, null, 0, 20);

    @Test
    void likelyColdGlobalReservesBeforeTransactionAndReleasesOnFailure() {
        var search = new JdbcRankedSearch(null, null, 1, true);
        assertThatThrownBy(
                        () ->
                                search.withEarlyAdmission(
                                        global,
                                        "ALL",
                                        reserved -> {
                                            assertThat(reserved).isTrue();
                                            assertThatThrownBy(
                                                            () ->
                                                                    search.withEarlyAdmission(
                                                                            global,
                                                                            "ALL",
                                                                            ignored -> {
                                                                                throw new AssertionError(
                                                                                        "Transaction"
                                                                                            + " must"
                                                                                            + " not start");
                                                                            }))
                                                    .isInstanceOf(CatalogException.class);
                                            throw new IllegalStateException("Transaction failed");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        boolean reused = search.withEarlyAdmission(global, "ALL", reserved -> reserved);
        assertThat(reused).isTrue();
    }

    @Test
    void workMemoryRequiresBoundedEarlyAdmissionAndAllowlistedValue() {
        assertThatThrownBy(() -> new JdbcRankedSearch(null, null, 2, true, 0, 0, 32))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JdbcRankedSearch(null, null, 2, false, 0, 0, 8))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JdbcRankedSearch(null, null, 0, true, 0, 0, 8))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JdbcRankedSearch(null, null, 5, true, 0, 0, 16))
                .isInstanceOf(IllegalArgumentException.class);
        new JdbcRankedSearch(null, null, 2, true, 0, 0, 8);
        new JdbcRankedSearch(null, null, 2, true, 0, 0, 16);
    }

    @Test
    void scopedTopicAndDisabledPolicyRetainExistingAdmissionOrder() {
        var search = new JdbcRankedSearch(null, null, 1, true);
        var scoped = new CatalogSearch("common", null, null, 0, 20, UUID.randomUUID());
        var topic = new CatalogSearch("common", null, UUID.randomUUID(), 0, 20);
        boolean scopedReserved = search.withEarlyAdmission(scoped, "ALL", reserved -> reserved);
        boolean topicReserved = search.withEarlyAdmission(topic, "ALL", reserved -> reserved);
        boolean disabledLimit =
                new JdbcRankedSearch(null, null, 0, true)
                        .withEarlyAdmission(global, "ALL", reserved -> reserved);
        boolean disabledEarly =
                new JdbcRankedSearch(null, null, 1, false)
                        .withEarlyAdmission(global, "ALL", reserved -> reserved);
        assertThat(scopedReserved).isFalse();
        assertThat(topicReserved).isFalse();
        assertThat(disabledLimit).isFalse();
        assertThat(disabledEarly).isFalse();
    }
}
