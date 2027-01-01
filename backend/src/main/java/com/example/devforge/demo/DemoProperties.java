package com.example.devforge.demo;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "devforge.demo")
public record DemoProperties(
    boolean enabled,
    long installationId,
    String githubOrg,
    int dailyLimit,
    Duration retention,
    int cleanupBatch) {

  public DemoProperties {
    if (dailyLimit <= 0) dailyLimit = 3;
    if (retention == null || retention.isNegative() || retention.isZero())
      retention = Duration.ofHours(24);
    if (cleanupBatch <= 0) cleanupBatch = 50;
    if (enabled && (installationId <= 0 || githubOrg == null || githubOrg.isBlank())) {
      throw new IllegalStateException(
          "Demo mode needs DEMO_GITHUB_INSTALLATION_ID and DEMO_GITHUB_ORG: the installation of the"
              + " GitHub App on the organization that receives demo repositories");
    }
  }
}
