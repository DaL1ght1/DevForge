package com.example.devforge.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MemoryRateLimiterTest {

  private Instant now = Instant.parse("2026-12-20T00:00:00Z");
  private final MemoryRateLimiter limiter =
      new MemoryRateLimiter(
          new Clock() {
            @Override
            public ZoneOffset getZone() {
              return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
              return this;
            }

            @Override
            public Instant instant() {
              return now;
            }
          });

  @Test
  void windowResetsAfterItsDuration() {
    assertThat(limiter.acquire("k", 2, Duration.ofMinutes(1)).allowed()).isTrue();
    assertThat(limiter.acquire("k", 2, Duration.ofMinutes(1)).allowed()).isTrue();
    RateLimiter.Decision blocked = limiter.acquire("k", 2, Duration.ofMinutes(1));
    assertThat(blocked.allowed()).isFalse();
    assertThat(blocked.retryAfterSeconds()).isEqualTo(60);

    now = now.plusSeconds(61);
    assertThat(limiter.acquire("k", 2, Duration.ofMinutes(1)).allowed()).isTrue();
  }
}
