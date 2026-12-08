package com.laoban.catalog;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Test-only, synchronous JDBC execution accounting. No SQL text leaves the proxy. */
final class RequestSqlProbe {
    static final String HEADER = "X-R4-Test-Sql-Token";

    record Counts(long executions, long selectCalls, long batchExecutions) {}

    record Ticket(String token, CompletableFuture<Counts> result, AtomicBoolean claimed) {}

    private static final class Counter {
        long executions;
        long selects;
        long batches;
    }

    private final ThreadLocal<Counter> current = new ThreadLocal<>();
    private final ConcurrentHashMap<String, Ticket> pending = new ConcurrentHashMap<>();

    Ticket register() {
        var ticket =
                new Ticket(
                        UUID.randomUUID().toString(),
                        new CompletableFuture<>(),
                        new AtomicBoolean());
        pending.put(ticket.token(), ticket);
        return ticket;
    }

    void begin(String token) {
        var ticket = pending.get(token);
        if (current.get() != null
                || ticket == null
                || !ticket.claimed().compareAndSet(false, true)) {
            throw new IllegalStateException("Invalid or duplicate SQL probe scope");
        }
        current.set(new Counter());
    }

    void finish(String token) {
        var counter = current.get();
        current.remove();
        var ticket = pending.get(token);
        if (ticket == null || counter == null) {
            throw new IllegalStateException("Missing SQL probe scope");
        }
        ticket.result().complete(new Counts(counter.executions, counter.selects, counter.batches));
    }

    Counts await(Ticket ticket) throws Exception {
        return ticket.result().get(10, TimeUnit.SECONDS);
    }

    void discard(Ticket ticket) {
        pending.remove(ticket.token(), ticket);
    }

    int pendingCount() {
        return pending.size();
    }

    Connection wrap(Connection connection) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            Object value = invoke(connection, method, args);
                            return switch (method.getName()) {
                                case "prepareCall" ->
                                        wrapStatement(
                                                (CallableStatement) value,
                                                CallableStatement.class,
                                                (String) args[0]);
                                case "prepareStatement" ->
                                        wrapStatement(
                                                (PreparedStatement) value,
                                                PreparedStatement.class,
                                                (String) args[0]);
                                case "createStatement" ->
                                        wrapStatement((Statement) value, Statement.class, null);
                                default -> value;
                            };
                        });
    }

    private Object wrapStatement(Statement statement, Class<?> type, String preparedSql) {
        return Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "execute", "executeQuery", "executeUpdate", "executeLargeUpdate" -> {
                            String sql =
                                    args != null && args.length > 0 && args[0] instanceof String
                                            ? (String) args[0]
                                            : preparedSql;
                            record(sql, false);
                        }
                        case "executeBatch", "executeLargeBatch" -> record(null, true);
                        default -> {}
                    }
                    return invoke(statement, method, args);
                });
    }

    private void record(String sql, boolean batch) {
        var counter = current.get();
        if (counter == null) return;
        counter.executions++;
        if (batch) counter.batches++;
        if (sql != null) {
            String normalized = sql.stripLeading().toLowerCase(Locale.ROOT);
            if (normalized.matches("(?s)^(select|with)\\b.*")) counter.selects++;
        }
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
