package com.example.devforge.ratelimit;

import java.time.Duration;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Fixed-window counter shared by every backend instance; one atomic round trip per request. */
@Slf4j
@Component
@ConditionalOnProperty(name = "devforge.ephemeral.store", havingValue = "redis")
public class RedisRateLimiter implements RateLimiter {

  static final String PREFIX = "devforge:ratelimit:";

  @SuppressWarnings("rawtypes")
  private static final RedisScript<List> SCRIPT =
      new DefaultRedisScript<>(
          """
          local count = redis.call('INCR', KEYS[1])
          if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
          return {count, redis.call('PTTL', KEYS[1])}
          """,
          List.class);

  private final StringRedisTemplate redis;

  public RedisRateLimiter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public Decision acquire(String key, int limit, Duration window) {
    try {
      List<?> result =
          redis.execute(SCRIPT, List.of(PREFIX + key), String.valueOf(window.toMillis()));
      long count = ((Number) result.get(0)).longValue();
      long ttlMillis = ((Number) result.get(1)).longValue();
      long retryAfter = Math.max(1, (ttlMillis + 999) / 1000);
      return new Decision(count <= limit, (int) Math.max(0, limit - count), retryAfter);
    } catch (RuntimeException e) {
      log.warn("Rate limiter unavailable, allowing request: {}", e.getMessage());
      return new Decision(true, limit, 0);
    }
  }
}
