package com.example.devforge.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class OutboxCleanupIntegrationTest {

  @MockitoBean KeycloakAdminClient keycloakAdminClient;

  @Autowired OutboxCleanup cleanup;
  @Autowired JdbcTemplate jdbc;
  @Autowired DataSource dataSource;

  private final List<UUID> inserted = new ArrayList<>();

  @AfterEach
  void removeInsertedRows() {
    for (UUID id : inserted) {
      jdbc.update("DELETE FROM outbox_event WHERE id = ?", id);
    }
    inserted.clear();
  }

  @Test
  void purgesOldSentRowsAndKeepsRecentAndUnsentOnes() {
    Instant now = Instant.now();
    UUID oldSent = insert(now.minus(8, ChronoUnit.DAYS));
    UUID recentSent = insert(now.minus(1, ChronoUnit.DAYS));
    UUID oldUnsent = insert(null);

    int purged = cleanup.purgeExpired();

    assertThat(purged).isGreaterThanOrEqualTo(1);
    assertThat(exists(oldSent)).isFalse();
    assertThat(exists(recentSent)).isTrue();
    assertThat(exists(oldUnsent)).isTrue();
  }

  @Test
  void doesNothingWhileAnotherConnectionHoldsTheAdvisoryLock() throws Exception {
    UUID oldSent = insert(Instant.now().minus(8, ChronoUnit.DAYS));

    try (Connection other = dataSource.getConnection()) {
      other.setAutoCommit(false);
      try (var statement = other.createStatement();
          var rs =
              statement.executeQuery(
                  "SELECT pg_try_advisory_xact_lock(hashtextextended('outbox-cleanup', 0))")) {
        assertThat(rs.next()).isTrue();
        assertThat(rs.getBoolean(1)).isTrue();
      }

      assertThat(cleanup.purgeExpired()).isZero();
      assertThat(exists(oldSent)).isTrue();

      other.rollback();
    }

    assertThat(cleanup.purgeExpired()).isGreaterThanOrEqualTo(1);
    assertThat(exists(oldSent)).isFalse();
  }

  private UUID insert(Instant sentAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO outbox_event (id, topic, message_key, payload, created_at, sent_at)"
            + " VALUES (?, 'requests', 'svc', '{}', ?, ?)",
        id,
        Timestamp.from(Instant.now().minus(9, ChronoUnit.DAYS)),
        sentAt == null ? null : Timestamp.from(sentAt));
    inserted.add(id);
    return id;
  }

  private boolean exists(UUID id) {
    Integer count =
        jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE id = ?", Integer.class, id);
    return count != null && count > 0;
  }
}
