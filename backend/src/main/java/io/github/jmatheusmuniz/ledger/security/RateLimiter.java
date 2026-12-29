package io.github.jmatheusmuniz.ledger.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimiter {

    private static final int MAX_ENTRIES = 10_000;

    private final Clock clock;
    private final Duration window;
    private final ConcurrentHashMap<String, WindowCounter> counters = new ConcurrentHashMap<>();

    @Autowired
    public RateLimiter(@Value("${app.rate-limit.window-seconds:60}") long windowSeconds) {
        this(Clock.systemUTC(), Duration.ofSeconds(windowSeconds));
    }

    RateLimiter(Clock clock, Duration window) {
        this.clock = clock;
        this.window = window;
    }

    public void check(String bucket, String clientKey, int maxRequests) {
        Instant now = clock.instant();
        String key = bucket + ":" + clientKey;

        if (counters.size() >= MAX_ENTRIES && !counters.containsKey(key)) {
            evictExpired(now);
            if (counters.size() >= MAX_ENTRIES) {
                throw new RateLimitExceededException(bucket);
            }
        }

        WindowCounter updated = counters.compute(key, (k, existing) -> {
            if (existing == null || !now.isBefore(existing.expiresAt())) {
                return new WindowCounter(now.plus(window), 1);
            }
            return new WindowCounter(existing.expiresAt(), existing.count() + 1);
        });

        if (updated.count() > maxRequests) {
            throw new RateLimitExceededException(bucket);
        }
    }

    private void evictExpired(Instant now) {
        counters.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
    }

    private record WindowCounter(Instant expiresAt, int count) {
    }
}
