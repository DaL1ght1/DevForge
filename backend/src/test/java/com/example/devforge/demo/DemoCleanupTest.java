package com.example.devforge.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.devforge.entity.AppService;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.service.implementation.ServiceTeardown;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class DemoCleanupTest {

  private static final Instant NOW = Instant.parse("2027-01-02T12:00:00Z");

  private final AppServiceRepository services = mock(AppServiceRepository.class);
  private final ServiceTeardown teardown = mock(ServiceTeardown.class);
  private final DemoUsageRepository usage = mock(DemoUsageRepository.class);
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final DemoCleanup cleanup = cleanup();

  @Test
  void archivesRepositoriesPastRetentionAndRemovesServicesWithoutOne() {
    given(jdbc.queryForObject(anyString(), eq(Boolean.class))).willReturn(true);
    AppService pushed = AppService.builder().id(UUID.randomUUID()).repositoryId(9L).build();
    AppService failed = AppService.builder().id(UUID.randomUUID()).build();
    given(services.findStandaloneCreatedBefore(eq(NOW.minus(24, ChronoUnit.HOURS)), any(), any()))
        .willReturn(List.of(pushed, failed));

    assertThat(cleanup.archiveExpired()).isEqualTo(2);

    verify(teardown).enqueue(pushed, ProvisioningAction.ARCHIVE);
    verify(services).delete(failed);
    verify(teardown, never()).enqueue(eq(failed), any());
    verify(usage).deleteOlderThan(NOW.minus(48, ChronoUnit.HOURS));
  }

  @Test
  void doesNothingWhileAnotherInstanceHoldsTheLock() {
    given(jdbc.queryForObject(anyString(), eq(Boolean.class))).willReturn(false);

    assertThat(cleanup.archiveExpired()).isZero();

    verify(services, never()).findStandaloneCreatedBefore(any(), any(), any());
  }

  private DemoCleanup cleanup() {
    PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    given(manager.getTransaction(any())).willReturn(new SimpleTransactionStatus());
    return new DemoCleanup(
        new DemoProperties(true, 4242, "devforge-demo", 3, null, 50),
        services,
        teardown,
        usage,
        jdbc,
        new TransactionTemplate(manager),
        Clock.fixed(NOW, ZoneOffset.UTC));
  }
}
