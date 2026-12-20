package com.example.devforge.ephemeral;

import com.example.devforge.security.TokenCipher;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Values are encrypted with {@link TokenCipher} because they include session tokens. */
@Component
@ConditionalOnProperty(name = "devforge.ephemeral.store", havingValue = "redis")
@RequiredArgsConstructor
public class RedisEphemeralStore implements EphemeralStore {

  static final String PREFIX = "devforge:";

  private final StringRedisTemplate redis;
  private final TokenCipher cipher;

  @Override
  public void put(String key, String value, Duration ttl) {
    redis.opsForValue().set(PREFIX + key, cipher.encrypt(value), ttl);
  }

  @Override
  public Optional<String> get(String key) {
    return Optional.ofNullable(redis.opsForValue().get(PREFIX + key)).map(cipher::decrypt);
  }

  @Override
  public Optional<String> take(String key) {
    return Optional.ofNullable(redis.opsForValue().getAndDelete(PREFIX + key)).map(cipher::decrypt);
  }

  @Override
  public void remove(String key) {
    redis.delete(PREFIX + key);
  }
}
