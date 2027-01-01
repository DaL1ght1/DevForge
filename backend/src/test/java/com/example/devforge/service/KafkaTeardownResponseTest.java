package com.example.devforge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.example.devforge.audit.AuditLog;
import com.example.devforge.client.ProvisionerClient.ProvisionResponse;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.live.ServiceChanged;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.ApplicationRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.service.implementation.KafkaServiceImplementation;
import com.example.devforge.service.implementation.ServiceTeardown;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.core.KafkaTemplate;

class KafkaTeardownResponseTest {

  private final AppServiceRepository services = mock(AppServiceRepository.class);
  private final ProvisioningJobRepository jobs = mock(ProvisioningJobRepository.class);
  private final ServiceTeardown teardown = mock(ServiceTeardown.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);

  @SuppressWarnings("unchecked")
  private final KafkaServiceImplementation listener =
      new KafkaServiceImplementation(
          mock(KafkaTemplate.class),
          services,
          mock(ApplicationRepository.class),
          jobs,
          teardown,
          events,
          mock(AuditLog.class),
          mock(com.example.devforge.notification.Notifier.class));

  private final UUID serviceId = UUID.randomUUID();
  private final UUID jobId = UUID.randomUUID();
  private AppService service;
  private ProvisioningJob job;

  @BeforeEach
  void setUp() {
    service = AppService.builder().id(serviceId).name("billing").build();
    job =
        ProvisioningJob.builder()
            .id(jobId)
            .service(service)
            .status(ProvisioningStatus.GENERATING)
            .build();
    when(services.findById(serviceId)).thenReturn(Optional.of(service));
    when(jobs.findById(jobId)).thenReturn(Optional.of(job));
  }

  private ProvisionResponse response(String status, String error) {
    return new ProvisionResponse(
        jobId,
        serviceId,
        null,
        "billing",
        null,
        "https://github.com/acme/billing",
        42L,
        status,
        error);
  }

  @Test
  void everyHandledResponseAnnouncesTheChange() {
    job.setAction(ProvisioningAction.ARCHIVE);
    service.setStatus(ServiceStatus.DELETING);

    listener.listenProvisionResponse(response("COMPLETED", null));

    verify(events).publishEvent(new ServiceChanged(jobId, serviceId, null));
  }

  @Test
  void completedTeardownRemovesTheService() {
    job.setAction(ProvisioningAction.ARCHIVE);
    service.setStatus(ServiceStatus.DELETING);

    listener.listenProvisionResponse(response("COMPLETED", null));

    verify(services).delete(service);
  }

  @Test
  void failedTeardownRestoresTheServiceWithAReason() {
    job.setAction(ProvisioningAction.DELETE);
    service.setStatus(ServiceStatus.DELETING);
    service.setDeleteMode(ProvisioningAction.DELETE);

    listener.listenProvisionResponse(response("FAILED", "403 Forbidden"));

    verify(services, never()).delete(any());
    assertThat(service.getStatus()).isEqualTo(ServiceStatus.PUSHED);
    assertThat(service.getDeleteMode()).isNull();
    assertThat(service.getFailureReason()).contains("403 Forbidden");
    assertThat(job.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
  }

  @Test
  void provisioningThatFinishesAfterDeleteStartsTheTeardown() {
    service.setStatus(ServiceStatus.DELETING);
    service.setDeleteMode(ProvisioningAction.DELETE);

    listener.listenProvisionResponse(response("COMPLETED", null));

    assertThat(service.getRepositoryId()).isEqualTo(42L);
    verify(teardown).enqueue(service, ProvisioningAction.DELETE);
    verify(services, never()).delete(any());
  }

  @Test
  void provisioningThatFailsAfterDeleteRemovesTheService() {
    service.setStatus(ServiceStatus.DELETING);

    listener.listenProvisionResponse(response("FAILED", "push failed"));

    verify(services).delete(service);
    verifyNoInteractions(teardown);
  }

  @Test
  void teardownThatCannotBeQueuedLeavesTheServiceVisible() {
    service.setStatus(ServiceStatus.DELETING);
    service.setDeleteMode(ProvisioningAction.ARCHIVE);
    doThrow(new ConflictException("installation removed")).when(teardown).enqueue(any(), any());

    listener.listenProvisionResponse(response("COMPLETED", null));

    assertThat(service.getStatus()).isEqualTo(ServiceStatus.PUSHED);
    assertThat(service.getFailureReason()).contains("installation removed");
  }
}
