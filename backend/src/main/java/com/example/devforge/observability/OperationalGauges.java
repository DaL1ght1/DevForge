package com.example.devforge.observability;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Samples backlog numbers from the database on a schedule, so a Prometheus scrape never waits on a
 * query. Both queries use partial or small indexes.
 */
@Slf4j
@Component
public class OperationalGauges {

  private final JdbcTemplate jdbc;
  private final AtomicLong outboxPending = new AtomicLong();
  private final AtomicLong outboxOldestSeconds = new AtomicLong();
  private final AtomicLong activeJobs = new AtomicLong();

  public OperationalGauges(JdbcTemplate jdbc, MeterRegistry registry) {
    this.jdbc = jdbc;
    Gauge.builder("devforge.outbox.pending", outboxPending, AtomicLong::doubleValue)
        .description("Outbox messages not yet sent to Kafka")
        .register(registry);
    Gauge.builder("devforge.outbox.oldest.age", outboxOldestSeconds, AtomicLong::doubleValue)
        .description("Age of the oldest unsent outbox message")
        .baseUnit("seconds")
        .register(registry);
    Gauge.builder("devforge.provisioning.active", activeJobs, AtomicLong::doubleValue)
        .description("Provisioning jobs queued or running")
        .register(registry);
  }

  @Scheduled(fixedDelayString = "${devforge.metrics.sample-interval:PT15S}", initialDelay = 5_000)
  public void sample() {
    try {
      jdbc.query(
          "SELECT count(*), min(created_at) FROM outbox_event WHERE sent_at IS NULL",
          rs -> {
            outboxPending.set(rs.getLong(1));
            Timestamp oldest = rs.getTimestamp(2);
            outboxOldestSeconds.set(
                oldest == null
                    ? 0
                    : Math.max(0, Duration.between(oldest.toInstant(), Instant.now()).toSeconds()));
          });
      Long active =
          jdbc.queryForObject(
              "SELECT count(*) FROM provisioning_job WHERE provisioning_status IN ('PENDING', 'GENERATING')",
              Long.class);
      activeJobs.set(active == null ? 0 : active);
    } catch (DataAccessException e) {
      log.debug("Skipping a metrics sample: {}", e.getMessage());
    }
  }
}
