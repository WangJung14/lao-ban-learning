package com.laoban.catalog.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

class SearchResilienceTest {
    @Test
    void bulkheadRejectsWithoutQueueingAndReleasesCapacity() {
        var now = new AtomicLong();
        var gate = new SearchResilience(2, 3, Duration.ofSeconds(30), now::get);
        var a = gate.acquire();
        var b = gate.acquire();
        assertThat(a).isNotNull();
        assertThat(b).isNotNull();
        assertThat(gate.acquire()).isNull();
        gate.finish(a, null);
        assertThat(gate.acquire()).isNotNull();
        gate.finish(b, true);
    }

    @Test
    void opensAndAllowsExactlyOneFencedProbe() {
        var now = new AtomicLong();
        var gate = new SearchResilience(8, 3, Duration.ofSeconds(30), now::get);
        var stale = gate.acquire();
        for (int i = 0; i < 3; i++) gate.finish(gate.acquire(), false);
        gate.finish(stale, true);
        assertThat(gate.acquire()).isNull();
        now.addAndGet(Duration.ofSeconds(30).toNanos());
        var probe = gate.acquire();
        assertThat(probe.probe()).isTrue();
        assertThat(gate.acquire()).isNull();
        gate.finish(probe, false);
        assertThat(gate.acquire()).isNull();
        now.addAndGet(Duration.ofSeconds(30).toNanos());
        probe = gate.acquire();
        gate.finish(probe, true);
        assertThat(gate.acquire().probe()).isFalse();
    }
}
