package io.github.jmatheusmuniz.ledger.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RateLimiterTest {

    @Test
    void allowsUpToLimitAndBlocksUntilWindowResets() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-28T23:00:00Z"));
        RateLimiter limiter = new RateLimiter(clock, Duration.ofSeconds(60));

        assertDoesNotThrow(() -> limiter.check("auth", "1.2.3.4", 2));
        assertDoesNotThrow(() -> limiter.check("auth", "1.2.3.4", 2));
        assertThrows(RateLimitExceededException.class, () -> limiter.check("auth", "1.2.3.4", 2));

        assertDoesNotThrow(() -> limiter.check("auth", "5.6.7.8", 2));
        assertDoesNotThrow(() -> limiter.check("recipient", "1.2.3.4", 2));

        clock.advance(Duration.ofSeconds(60));
        assertDoesNotThrow(() -> limiter.check("auth", "1.2.3.4", 2));
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        private void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
