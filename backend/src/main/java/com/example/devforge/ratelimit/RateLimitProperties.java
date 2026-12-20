package com.example.devforge.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "devforge.rate-limit")
public record RateLimitProperties(boolean enabled, Rule auth, Rule create, Rule preview) {

  public record Rule(int limit, Duration window) {}

  public RateLimitProperties {
    if (auth == null) auth = new Rule(20, Duration.ofMinutes(1));
    if (create == null) create = new Rule(20, Duration.ofHours(1));
    if (preview == null) preview = new Rule(60, Duration.ofMinutes(1));
  }
}
