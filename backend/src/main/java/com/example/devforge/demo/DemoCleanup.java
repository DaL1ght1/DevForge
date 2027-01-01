package com.example.devforge.demo;

import com.example.devforge.entity.AppService;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.service.implementation.ServiceTeardown;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Archives demo repositories once they are older than the retention period, and removes their
 * services. Runs on one instance at a time thanks to a transaction-scoped advisory lock, in batches
 * so a backlog cannot turn into one huge transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemoCleanup {

  private static final String LOCK =
      "SELECT pg_try_advisory_xact_lock(hashtextextended('demo-cleanup', 0))";

  private final DemoProperties demo;
  private final AppServiceRepository services;
  private final ServiceTeardown teardown;
  private final DemoUsageRepository usage;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transactions;
  private final Clock clock;

  @Scheduled(fixedDelay = 10, initialDelay = 1, timeUnit = TimeUnit.MINUTES)
  public void scheduled() {
    if (demo.enabled()) {
      archiveExpired();
    }
  }

  public int archiveExpired() {
    Integer handled =
        transactions.execute(
            status -> {
              if (!Boolean.TRUE.equals(jdbc.queryForObject(LOCK, Boolean.class))) {
                return 0;
              }
              Instant now = clock.instant();
              List<AppService> expired =
                  services.findStandaloneCreatedBefore(
                      now.minus(demo.retention()),
                      EnumSet.of(ServiceStatus.PUSHED, ServiceStatus.FAILED),
                      PageRequest.of(0, demo.cleanupBatch()));
              for (AppService service : expired) {
                if (service.getRepositoryId() != null) {
                  teardown.enqueue(service, ProvisioningAction.ARCHIVE);
                  services.save(service);
                } else {
                  services.delete(service);
                }
              }
              usage.deleteOlderThan(now.minus(DemoQuota.WINDOW.plus(Duration.ofDays(1))));
              return expired.size();
            });
    int count = handled == null ? 0 : handled;
    if (count > 0) {
      log.info("Demo cleanup archived or removed {} expired services", count);
    }
    return count;
  }
}
