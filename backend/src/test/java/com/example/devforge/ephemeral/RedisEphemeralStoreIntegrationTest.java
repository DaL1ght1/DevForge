package com.example.devforge.ephemeral;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.example.devforge.config.github.GithubAppProperties;
import com.example.devforge.security.TokenCipher;
import java.time.Duration;
import java.util.Base64;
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
class RedisEphemeralStoreIntegrationTest {

  @Container
  static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);

  private static LettuceConnectionFactory connections;
  private static StringRedisTemplate redis;
  private static RedisEphemeralStore store;

  @BeforeAll
  static void connect() {
    connections =
        new LettuceConnectionFactory(
            new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
    connections.afterPropertiesSet();
    connections.start();
    redis = new StringRedisTemplate(connections);
    String key = Base64.getEncoder().encodeToString(new byte[32]);
    store =
        new RedisEphemeralStore(
            redis,
            new TokenCipher(new GithubAppProperties(null, null, null, null, key, null, null)));
  }

  @AfterAll
  static void close() {
    connections.destroy();
  }

  @Test
  void takeIsSingleUseAcrossInstances() {
    store.put("oauth:ticket:a", "secret-token", Duration.ofMinutes(1));

    assertThat(store.get("oauth:ticket:a")).contains("secret-token");
    assertThat(store.take("oauth:ticket:a")).contains("secret-token");
    assertThat(store.take("oauth:ticket:a")).isEmpty();
  }

  @Test
  void valuesAreEncryptedAtRestAndNamespaced() {
    store.put("oauth:signup:b", "refresh-token-value", Duration.ofMinutes(1));

    String raw = redis.opsForValue().get(RedisEphemeralStore.PREFIX + "oauth:signup:b");
    assertThat(raw).isNotNull().doesNotContain("refresh-token-value");
  }

  @Test
  void entriesExpire() {
    store.put("github:link:c", "pending", Duration.ofSeconds(1));

    await()
        .atMost(Duration.ofSeconds(5))
        .untilAsserted(() -> assertThat(store.get("github:link:c")).isEmpty());
  }

  @Test
  void removeDeletesTheEntry() {
    store.put("preview:d", "request", Duration.ofMinutes(1));
    store.remove("preview:d");

    assertThat(store.get("preview:d")).isEmpty();
  }
}
