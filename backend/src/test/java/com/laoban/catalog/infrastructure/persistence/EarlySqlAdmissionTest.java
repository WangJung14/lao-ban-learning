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
        assertThat(search.withEarlyAdmission(global, "ALL", reserved -> reserved)).isTrue();
    }

    @Test
    void scopedTopicAndDisabledPolicyRetainExistingAdmissionOrder() {
        var search = new JdbcRankedSearch(null, null, 1, true);
        var scoped = new CatalogSearch("common", null, null, 0, 20, UUID.randomUUID());
        var topic = new CatalogSearch("common", null, UUID.randomUUID(), 0, 20);
        assertThat(search.withEarlyAdmission(scoped, "ALL", reserved -> reserved)).isFalse();
        assertThat(search.withEarlyAdmission(topic, "ALL", reserved -> reserved)).isFalse();
        assertThat(
                        new JdbcRankedSearch(null, null, 0, true)
                                .withEarlyAdmission(global, "ALL", reserved -> reserved))
                .isFalse();
        assertThat(
                        new JdbcRankedSearch(null, null, 1, false)
                                .withEarlyAdmission(global, "ALL", reserved -> reserved))
                .isFalse();
    }
}
