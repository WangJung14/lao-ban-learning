package com.laoban.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

class MvpBenchmarkPlanTest {
    @Test
    void fullSchedulesAreDeterministicBalancedAndWithinTheClientBudget() {
        for (int clients : List.of(5, 10)) {
            int waves = MvpBenchmarkPlan.fullWaves(clients);
            var schedule = MvpBenchmarkPlan.schedule(clients, waves, 1);
            assertThat(schedule).hasSize(waves);
            assertThat(schedule).isEqualTo(MvpBenchmarkPlan.schedule(clients, waves, 1));
            assertThat(schedule).isNotEqualTo(MvpBenchmarkPlan.schedule(clients, waves, 2));
            for (var wave : schedule) {
                assertThat(wave).hasSize(clients);
                assertThat(wave.stream().filter(q -> q.group().equals("warm")).count())
                        .isEqualTo(1);
                assertThat(wave.stream().filter(q -> q.group().equals("detail")).count())
                        .isEqualTo(1);
            }
            var cold =
                    schedule.stream()
                            .flatMap(List::stream)
                            .filter(q -> MvpBenchmarkPlan.COLD.contains(q.group()))
                            .toList();
            var counts =
                    cold.stream()
                            .collect(
                                    Collectors.groupingBy(
                                            MvpBenchmarkPlan.Query::group, Collectors.counting()));
            int n = cold.size();
            assertThat(counts)
                    .containsExactlyInAnyOrderEntriesOf(
                            Map.of(
                                    "sequential", n * 30L / 100,
                                    "random", n * 20L / 100,
                                    "selective", n * 20L / 100,
                                    "missing", n * 15L / 100,
                                    "language", n * 15L / 100));
            assertThat(counts.values()).allMatch(count -> count >= 100);
            var paths =
                    cold.stream()
                            .map(q -> q.path(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3)))
                            .toList();
            assertThat(paths).doesNotHaveDuplicates();
            assertThat(paths)
                    .doesNotContain(
                            new MvpBenchmarkPlan.Query("warm", "common", 0, 20, "")
                                    .path(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3)));
        }
    }

    @Test
    void rejectsUnsupportedClientCountsRoundsAndDurations() {
        assertThatThrownBy(() -> MvpBenchmarkPlan.schedule(20, 120, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MvpBenchmarkPlan.schedule(5, 241, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MvpBenchmarkPlan.schedule(5, 20, 4))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void seedOracleDerivesKnownIdentitiesAndRankedResultsWithoutAnApi() {
        assertThat(MvpBenchmarkPlan.seedId("word", 1).toString())
                .isEqualTo("14e2c981-be5b-5315-27c5-3950c830c278");
        assertThat(MvpBenchmarkPlan.seedId("char", 1).toString())
                .isEqualTo("9cfc7d9f-77b8-1412-f9d9-5294db6c7863");
        var rows = MvpBenchmarkPlan.seedEntities();
        assertThat(rows).hasSize(804);
        var broad = MvpBenchmarkPlan.rank("common", rows);
        assertThat(broad).hasSize(503);
        assertThat(broad).allMatch(h -> h.match().type().equals("VI_PREFIX"));
        assertThat(broad.stream().map(h -> h.entity().id().toString()).toList()).isSorted();
        assertThat(MvpBenchmarkPlan.rank("needleunique", rows)).hasSize(1);
        assertThat(MvpBenchmarkPlan.rank("a", rows)).hasSize(804);
        assertThat(MvpBenchmarkPlan.rank("ā", rows)).isEqualTo(MvpBenchmarkPlan.rank("a1", rows));
        assertThat(MvpBenchmarkPlan.rank("r5absenttoken1", rows)).isEmpty();
        assertThat(MvpBenchmarkPlan.rank("cómmòn sample 504", rows)).hasSize(1);
        assertThat(
                        MvpBenchmarkPlan.page(
                                broad,
                                new MvpBenchmarkPlan.Query("sequential", "common", 25, 20, "")))
                .hasSize(3);
        assertThat(
                        MvpBenchmarkPlan.page(
                                broad,
                                new MvpBenchmarkPlan.Query("sequential", "common", 26, 20, "")))
                .isEmpty();
    }

    @Test
    void metricsRejectPerSegmentOverloadProtectedRejectionAndInsufficientEvidence() {
        var ten = samples(100, 10, 100, null);
        assertThat(MvpBenchmarkPlan.metrics(ten, "missing", true).get("passed")).isEqualTo(true);
        assertThat(MvpBenchmarkPlan.metrics(ten, "warm", true).get("passed")).isEqualTo(false);
        assertThat(MvpBenchmarkPlan.metrics(ten, "missing", false).get("passed")).isEqualTo(false);
        var eleven = samples(100, 11, 100, null);
        assertThat(MvpBenchmarkPlan.metrics(eleven, "missing", true).get("passed"))
                .isEqualTo(false);
        var aggregate = new ArrayList<>(eleven);
        aggregate.addAll(samples(900, 0, 100, null));
        assertThat(MvpBenchmarkPlan.metrics(aggregate, "cold", true).get("passed")).isEqualTo(true);
        assertThat(
                        MvpBenchmarkPlan.metrics(samples(99, 0, 100, null), "detail", false)
                                .get("passed"))
                .isEqualTo(false);
        assertThat(
                        MvpBenchmarkPlan.metrics(
                                        samples(100, 0, 100, "PARITY_MISMATCH"), "warm", false)
                                .get("passed"))
                .isEqualTo(false);
    }

    @Test
    void routeProofDistinguishesDefinitiveMissingIndexFromTransportFailure() {
        assertThat(MvpBenchmarkPlan.routeVerified("missing", 0, 0, 1, 10, 20)).isTrue();
        assertThat(MvpBenchmarkPlan.routeVerified("missing", 0, 2, 0, 10, 20)).isFalse();
        assertThat(MvpBenchmarkPlan.routeVerified("missing", 0, 0, 1, 0, 20)).isFalse();
        assertThat(MvpBenchmarkPlan.routeVerified("transport", 0, 2, 0, 0, 20)).isTrue();
        assertThat(MvpBenchmarkPlan.routeVerified("slow", 0, 0, 1, 10, 20)).isFalse();
        assertThat(MvpBenchmarkPlan.routeVerified("healthy", 19, 0, 0, 0, 20)).isFalse();
        assertThat(MvpBenchmarkPlan.routeVerified("recovery", 20, 0, 0, 0, 20)).isTrue();
    }

    @Test
    void allAttemptAndSuccessfulP95AreIndependent() {
        var rows = new ArrayList<>(samples(90, 0, 100, null));
        rows.addAll(samples(10, 10, 1500, null));
        var result = MvpBenchmarkPlan.metrics(rows, "missing", true);
        assertThat(result.get("successP95Ms")).isEqualTo(100.0);
        assertThat(result.get("attemptP95Ms")).isEqualTo(1500.0);
        assertThat(result.get("passed")).isEqualTo(false);
    }

    private static List<MvpBenchmarkPlan.Sample> samples(
            int n, int rejected, int ms, String error) {
        var result = new ArrayList<MvpBenchmarkPlan.Sample>();
        for (int i = 0; i < n; i++) {
            result.add(
                    new MvpBenchmarkPlan.Sample(
                            i, 0, "test", i < rejected ? 503 : 200, ms * 1_000_000L, error, 1, 1));
        }
        return result;
    }
}
