package com.laoban.identity.application.port.out;
import java.time.Instant;
public interface RateLimitRepository {
    boolean acquire(String scope, String subjectHash, Instant windowStart, int limit);
}
