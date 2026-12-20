package com.example.devforge.ephemeral;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "devforge.ephemeral.store",
    havingValue = "memory",
    matchIfMissing = true)
public class MemoryEphemeralStore implements EphemeralStore {

  private record Entry(String value, Instant expiresAt) {}

  private final Map<String, Entry> entries = new ConcurrentHashMap<>();
  private final Clock clock;

  public MemoryEphemeralStore() {
    this(Clock.systemUTC());
  }

  public MemoryEphemeralStore(Clock clock) {
    this.clock = clock;
  }

  @Override
  public void put(String key, String value, Duration ttl) {
    Instant now = clock.instant();
    entries.values().removeIf(e -> now.isAfter(e.expiresAt()));
    entries.put(key, new Entry(value, now.plus(ttl)));
  }

  @Override
  public Optional<String> get(String key) {
    return live(entries.get(key));
  }

  @Override
  public Optional<String> take(String key) {
    return live(entries.remove(key));
  }

  @Override
  public void remove(String key) {
    entries.remove(key);
  }

  private Optional<String> live(Entry entry) {
    if (entry == null || clock.instant().isAfter(entry.expiresAt())) return Optional.empty();
    return Optional.of(entry.value());
  }
}
