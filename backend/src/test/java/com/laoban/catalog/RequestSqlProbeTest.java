package com.laoban.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

class RequestSqlProbeTest {
    @Test
    void countsExecutionsNotPreparationAndClearsReusedThread() throws Exception {
        var probe = new RequestSqlProbe();
        var physical = mock(Connection.class);
        var prepared = mock(PreparedStatement.class);
        var direct = mock(Statement.class);
        when(physical.prepareStatement("SELECT 1")).thenReturn(prepared);
        when(physical.createStatement()).thenReturn(direct);
        when(direct.executeUpdate("UPDATE t SET x=1")).thenThrow(new SQLException("failed"));
        var connection = probe.wrap(physical);
        var ticket = probe.register();
        probe.begin(ticket.token());
        try {
            var query = connection.prepareStatement("SELECT 1");
            query.executeQuery();
            query.execute();
            var statement = connection.createStatement();
            assertThatThrownBy(() -> statement.executeUpdate("UPDATE t SET x=1"))
                    .isInstanceOf(SQLException.class);
            statement.addBatch("UPDATE t SET x=2");
            statement.executeBatch();
            statement.execute("WITH x AS (SELECT 1) SELECT * FROM x");
        } finally {
            probe.finish(ticket.token());
        }
        assertThat(probe.await(ticket)).isEqualTo(new RequestSqlProbe.Counts(5, 3, 1));
        probe.discard(ticket);
        connection.createStatement().execute("SELECT 9");
        var next = probe.register();
        probe.begin(next.token());
        probe.finish(next.token());
        assertThat(probe.await(next)).isEqualTo(new RequestSqlProbe.Counts(0, 0, 0));
        probe.discard(next);
        assertThat(probe.pendingCount()).isZero();
    }

    @Test
    void concurrentRequestsNeverShareCounts() throws Exception {
        var probe = new RequestSqlProbe();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> runRequest(probe, ready, start, 1));
            var second = executor.submit(() -> runRequest(probe, ready, start, 7));
            try {
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            } finally {
                start.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS))
                    .isEqualTo(new RequestSqlProbe.Counts(1, 1, 0));
            assertThat(second.get(5, TimeUnit.SECONDS))
                    .isEqualTo(new RequestSqlProbe.Counts(7, 7, 0));
        }
        assertThat(probe.pendingCount()).isZero();
    }

    @Test
    void rejectsUnknownAndDuplicateCorrelationTokens() throws Exception {
        var probe = new RequestSqlProbe();
        assertThatThrownBy(() -> probe.begin("unknown")).isInstanceOf(IllegalStateException.class);
        var ticket = probe.register();
        probe.begin(ticket.token());
        assertThatThrownBy(() -> probe.begin(ticket.token()))
                .isInstanceOf(IllegalStateException.class);
        probe.finish(ticket.token());
        assertThatThrownBy(() -> probe.begin(ticket.token()))
                .isInstanceOf(IllegalStateException.class);
        probe.discard(ticket);
        assertThat(probe.pendingCount()).isZero();
    }

    private RequestSqlProbe.Counts runRequest(
            RequestSqlProbe probe, CountDownLatch ready, CountDownLatch start, int count)
            throws Exception {
        var physical = mock(Connection.class);
        when(physical.createStatement()).thenReturn(mock(Statement.class));
        var ticket = probe.register();
        try {
            probe.begin(ticket.token());
            try {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                var statement = probe.wrap(physical).createStatement();
                for (int i = 0; i < count; i++) statement.execute("SELECT 1");
            } finally {
                probe.finish(ticket.token());
            }
            return probe.await(ticket);
        } finally {
            probe.discard(ticket);
        }
    }
}
