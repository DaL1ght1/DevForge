package com.example.devforge.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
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

  private UUID insert(Instant sentAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO outbox_event (id, topic, message_key, payload, created_at, sent_at)"
            + " VALUES (?, 'requests', 'svc', '{}', ?, ?)",
        id,
        Timestamp.from(Instant.now().minus(9, ChronoUnit.DAYS)),
        sentAt == null ? null : Timestamp.from(sentAt));
    return id;
  }

  private boolean exists(UUID id) {
    Integer count =
        jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE id = ?", Integer.class, id);
    return count != null && count > 0;
  }
}
