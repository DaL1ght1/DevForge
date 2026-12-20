package com.example.devforge.ephemeral;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MemoryEphemeralStoreTest {

  private Instant now = Instant.parse("2026-12-20T00:00:00Z");
  private final Clock clock =
      new Clock() {
        @Override
        public ZoneOffset getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
          return this;
        }

        @Override
        public Instant instant() {
          return now;
        }
      };
  private final MemoryEphemeralStore store = new MemoryEphemeralStore(clock);

  @Test
  void takeIsSingleUse() {
    store.put("k", "v", Duration.ofMinutes(1));

    assertThat(store.take("k")).contains("v");
    assertThat(store.take("k")).isEmpty();
  }

  @Test
  void expiredEntriesAreInvisible() {
    store.put("k", "v", Duration.ofSeconds(30));
    now = now.plusSeconds(31);

    assertThat(store.get("k")).isEmpty();
    assertThat(store.take("k")).isEmpty();
  }
}
