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
 * grow with every provisioning job. Runs on one instance at a time thanks to a transaction-scoped
 * advisory lock, in batches so a backlog cannot turn into one huge transaction. Unsent rows are
 * never touched.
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

  @Scheduled(fixedDelay = 1, initialDelay = 5, timeUnit = TimeUnit.HOURS)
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
      log.info("Outbox cleanup purged {} sent rows older than {}", total, outbox.retention());
    }
    return total;
  }
}
