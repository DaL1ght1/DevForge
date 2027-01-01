package com.example.devforge.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.example.devforge.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxCleanupTest {

  private static final Instant NOW = Instant.parse("2027-01-09T12:00:00Z");

  private final OutboxEventRepository events = mock(OutboxEventRepository.class);
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final OutboxCleanup cleanup =
      new OutboxCleanup(
          new OutboxProperties(Duration.ofDays(7), 2),
          events,
          jdbc,
          inlineTransactions(),
          Clock.fixed(NOW, ZoneOffset.UTC));

  private static TransactionTemplate inlineTransactions() {
    TransactionTemplate transactions = mock(TransactionTemplate.class);
    given(transactions.execute(any()))
        .willAnswer(
            invocation -> {
              org.springframework.transaction.support.TransactionCallback<?> callback =
                  invocation.getArgument(0);
              return callback.doInTransaction(new SimpleTransactionStatus());
            });
    return transactions;
  }

  @Test
  void purgesSentRowsOlderThanRetentionInBatches() {
    given(jdbc.queryForObject(anyString(), eq(Boolean.class))).willReturn(true);
    Instant before = NOW.minus(Duration.ofDays(7));
    given(events.deleteSentBefore(before, 2)).willReturn(2, 1);

    assertThat(cleanup.purgeExpired()).isEqualTo(3);

    verify(events, times(2)).deleteSentBefore(before, 2);
  }

  @Test
  void doesNothingWhileAnotherInstanceHoldsTheLock() {
    given(jdbc.queryForObject(anyString(), eq(Boolean.class))).willReturn(false);

    assertThat(cleanup.purgeExpired()).isZero();

    verify(events, never()).deleteSentBefore(any(), anyInt());
  }
}
