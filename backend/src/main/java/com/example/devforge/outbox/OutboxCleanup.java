package com.example.devforge.outbox;

import com.example.devforge.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes outbox rows that were sent longer ago than the retention period, so the table does not
 * grow with every provisioning job. Deletes in batches, each in its own transaction, so a backlog
 * cannot turn into one huge transaction; a transaction-scoped advisory lock keeps two instances
 * from purging at the same time. Unsent rows are never touched.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxCleanup {

  private static final String LOCK =
      "SELECT pg_try_advisory_xact_lock(hashtextextended('outbox-cleanup', 0))";

  private final OutboxProperties outbox;
  private final OutboxEventRepository events;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transactions;
  private final Clock clock;

  @Scheduled(fixedDelay = 60, initialDelay = 5, timeUnit = TimeUnit.MINUTES)
  public void scheduled() {
    purgeExpired();
  }

  public int purgeExpired() {
    Instant before = clock.instant().minus(outbox.retention());
    int total = 0;
    int deleted;
    do {
      Integer batch =
          transactions.execute(
              status -> {
                if (!Boolean.TRUE.equals(jdbc.queryForObject(LOCK, Boolean.class))) {
                  return 0;
                }
                return events.deleteSentBefore(before, outbox.purgeBatch());
              });
      deleted = batch == null ? 0 : batch;
      total += deleted;
    } while (deleted == outbox.purgeBatch());
    if (total > 0) {
      log.info("Outbox cleanup purged {} sent rows sent before {}", total, before);
    }
    return total;
  }
}
