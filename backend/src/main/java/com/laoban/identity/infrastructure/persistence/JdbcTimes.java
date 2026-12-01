package com.laoban.identity.infrastructure.persistence;
import java.sql.Timestamp;
import java.time.Instant;
final class JdbcTimes {
    private JdbcTimes() {}
    static Timestamp ts(Instant value) { return Timestamp.from(value); }
}
