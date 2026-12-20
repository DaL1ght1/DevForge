package com.example.devforge.ephemeral;

import java.time.Duration;
import java.util.Optional;

/**
 * Short-lived key/value state (login tickets, OAuth state, preview requests) that every backend
 * instance must see. Backed by Redis in production and by process memory otherwise.
 */
public interface EphemeralStore {

  void put(String key, String value, Duration ttl);

  Optional<String> get(String key);

  /** Atomically reads and removes the value, so a one-time token can only be used once. */
  Optional<String> take(String key);

  void remove(String key);
}
