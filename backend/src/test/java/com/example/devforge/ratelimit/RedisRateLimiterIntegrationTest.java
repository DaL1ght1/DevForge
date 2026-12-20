package com.example.devforge.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class RedisRateLimiterIntegrationTest {

  @Container
  static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);

  private static LettuceConnectionFactory connections;
  private static RedisRateLimiter limiter;

  @BeforeAll
  static void connect() {
    connections =
        new LettuceConnectionFactory(
            new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
    connections.afterPropertiesSet();
    connections.start();
    limiter = new RedisRateLimiter(new StringRedisTemplate(connections));
  }

  @AfterAll
  static void close() {
    connections.destroy();
  }

  @Test
  void limitIsSharedAndWindowExpires() throws Exception {
    String key = "create:user:" + UUID.randomUUID();

    RateLimiter.Decision first = limiter.acquire(key, 2, Duration.ofSeconds(1));
    RateLimiter.Decision second = limiter.acquire(key, 2, Duration.ofSeconds(1));
    RateLimiter.Decision third = limiter.acquire(key, 2, Duration.ofSeconds(1));

    assertThat(first.allowed()).isTrue();
    assertThat(first.remaining()).isEqualTo(1);
    assertThat(second.allowed()).isTrue();
    assertThat(third.allowed()).isFalse();
    assertThat(third.retryAfterSeconds()).isBetween(1L, 1L);

    Thread.sleep(1_200);
    assertThat(limiter.acquire(key, 2, Duration.ofSeconds(1)).allowed()).isTrue();
  }

  @Test
  void unreachableRedisFailsOpen() {
    LettuceConnectionFactory dead =
        new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1));
    dead.afterPropertiesSet();
    dead.start();
    try {
      assertThat(
              new RedisRateLimiter(new StringRedisTemplate(dead))
                  .acquire("k", 1, Duration.ofSeconds(1))
                  .allowed())
          .isTrue();
    } finally {
      dead.destroy();
    }
  }
}
