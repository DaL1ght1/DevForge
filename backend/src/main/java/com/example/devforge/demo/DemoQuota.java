package com.example.devforge.demo;

import com.example.devforge.entity.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caps how many repositories each user can create in the demo over a rolling 24 hours. The count
 * and the insert run under a transaction-scoped advisory lock per user, so two requests sent at
 * once cannot both take the last slot.
 */
@Component
@RequiredArgsConstructor
public class DemoQuota {

  static final Duration WINDOW = Duration.ofHours(24);
  private static final String LOCK = "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))";

  private final DemoProperties demo;
  private final DemoUsageRepository usage;
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public record Status(long used, int limit, Instant resetsAt) {}

  @Transactional(propagation = Propagation.MANDATORY)
  public void reserve(User user) {
    if (!demo.enabled()) {
      return;
    }
    jdbc.query(LOCK, rs -> {}, "demo-quota:" + user.getId());
    Instant since = clock.instant().minus(WINDOW);
    if (usage.countByUserIdAndCreatedAtAfter(user.getId(), since) >= demo.dailyLimit()) {
      throw new DemoLimitReachedException(demo.dailyLimit(), resetsAt(user, since));
    }
    usage.save(DemoUsage.builder().userId(user.getId()).build());
  }

  @Transactional(readOnly = true)
  public Status status(User user) {
    Instant since = clock.instant().minus(WINDOW);
    long used = usage.countByUserIdAndCreatedAtAfter(user.getId(), since);
    return new Status(used, demo.dailyLimit(), used == 0 ? null : resetsAt(user, since));
  }

  private Instant resetsAt(User user, Instant since) {
    return usage
        .findFirstByUserIdAndCreatedAtAfterOrderByCreatedAtAsc(user.getId(), since)
        .map(first -> first.getCreatedAt().plus(WINDOW))
        .orElseGet(clock::instant)
        .truncatedTo(ChronoUnit.SECONDS);
  }
}
