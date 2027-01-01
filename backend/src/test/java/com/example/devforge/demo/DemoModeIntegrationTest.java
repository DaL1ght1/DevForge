package com.example.devforge.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.entity.User;
import com.example.devforge.repository.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
    properties = {
      "devforge.demo.enabled=true",
      "devforge.demo.installation-id=4242",
      "devforge.demo.github-org=devforge-demo",
      "devforge.demo.daily-limit=3"
    })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DemoModeIntegrationTest {

  @MockitoBean KeycloakAdminClient keycloakAdminClient;

  @Autowired MockMvc mockMvc;
  @Autowired DemoQuota quota;
  @Autowired DemoCleanup cleanup;
  @Autowired UserRepository users;
  @Autowired TransactionTemplate transactions;
  @Autowired JdbcTemplate jdbc;

  @Test
  void demoSettingsArePublic() throws Exception {
    mockMvc
        .perform(get("/demo"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(true))
        .andExpect(jsonPath("$.githubOrg").value("devforge-demo"))
        .andExpect(jsonPath("$.dailyLimit").value(3))
        .andExpect(jsonPath("$.retentionHours").value(24));
  }

  @Test
  void concurrentRequestsCannotExceedTheDailyLimit() throws Exception {
    User user = user();
    int attempts = 10;
    AtomicInteger allowed = new AtomicInteger();
    AtomicInteger refused = new AtomicInteger();
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(attempts)) {
      Future<?>[] futures = new Future<?>[attempts];
      for (int i = 0; i < attempts; i++) {
        futures[i] =
            pool.submit(
                () -> {
                  start.await();
                  try {
                    transactions.executeWithoutResult(s -> quota.reserve(user));
                    allowed.incrementAndGet();
                  } catch (DemoLimitReachedException e) {
                    refused.incrementAndGet();
                  }
                  return null;
                });
      }
      start.countDown();
      for (Future<?> f : futures) {
        f.get();
      }
    }

    assertThat(allowed).hasValue(3);
    assertThat(refused).hasValue(attempts - 3);
    DemoQuota.Status status = quota.status(user);
    assertThat(status.used()).isEqualTo(3);
    assertThat(status.resetsAt())
        .isBetween(
            Instant.now().plus(23, ChronoUnit.HOURS), Instant.now().plus(25, ChronoUnit.HOURS));
  }

  @Test
  void eachUserHasTheirOwnAllowance() {
    User first = user();
    User second = user();
    for (int i = 0; i < 3; i++) {
      transactions.executeWithoutResult(s -> quota.reserve(first));
    }
    transactions.executeWithoutResult(s -> quota.reserve(second));
    assertThat(quota.status(second).used()).isEqualTo(1);
  }

  @Test
  void cleanupForgetsUsageOlderThanTheWindow() {
    User user = user();
    jdbc.update(
        "INSERT INTO demo_usage (id, user_id, created_at) VALUES (?, ?, ?)",
        UUID.randomUUID(),
        user.getId(),
        Timestamp.from(Instant.now().minus(3, ChronoUnit.DAYS)));

    cleanup.archiveExpired();

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM demo_usage WHERE user_id = ?", Long.class, user.getId()))
        .isZero();
  }

  private User user() {
    String id = UUID.randomUUID().toString().replace("-", "");
    return users.save(
        User.builder()
            .keycloakId(UUID.randomUUID())
            .username("d" + id.substring(0, 12))
            .email(id + "@example.com")
            .firstName("Demo")
            .lastName("Visitor")
            .build());
  }
}
