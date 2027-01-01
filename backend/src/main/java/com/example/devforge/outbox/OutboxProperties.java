package com.example.devforge.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "devforge.outbox")
public record OutboxProperties(Duration retention, int purgeBatch) {

  public OutboxProperties {
    if (retention == null || retention.isNegative() || retention.isZero())
      retention = Duration.ofDays(7);
    if (purgeBatch <= 0) purgeBatch = 100;
  }
}
