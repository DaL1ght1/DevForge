package com.example.devforge.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Fixed-window counter for a single backend instance. */
@Component
@ConditionalOnProperty(
    name = "devforge.ephemeral.store",
    havingValue = "memory",
    matchIfMissing = true)
public class MemoryRateLimiter implements RateLimiter {

  private record Window(Instant resetsAt, int count) {}

  private final Map<String, Window> windows = new ConcurrentHashMap<>();
  private final Clock clock;

  public MemoryRateLimiter() {
    this(Clock.systemUTC());
  }

  public MemoryRateLimiter(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Decision acquire(String key, int limit, Duration window) {
    Instant now = clock.instant();
    if (windows.size() > 10_000) {
      windows.values().removeIf(w -> !now.isBefore(w.resetsAt()));
    }
    Window current =
        windows.compute(
            key,
            (_, w) ->
                w == null || !now.isBefore(w.resetsAt())
                    ? new Window(now.plus(window), 1)
                    : new Window(w.resetsAt(), w.count() + 1));
    long retryAfter = Math.max(1, Duration.between(now, current.resetsAt()).toSeconds());
    return new Decision(current.count() <= limit, Math.max(0, limit - current.count()), retryAfter);
  }
}
