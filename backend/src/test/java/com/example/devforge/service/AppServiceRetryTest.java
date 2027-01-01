package com.example.devforge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.when;

import com.example.devforge.audit.AuditLog;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.client.ServiceBlueprintResolver;
import com.example.devforge.dto.ProvisionRequestedEvent;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.GithubAccountType;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.GithubInstallationStatus;
import com.example.devforge.entity.OutboxEvent;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.entity.WorkspaceType;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.GithubNotConnectedException;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.GithubInstallationRepository;
import com.example.devforge.repository.OutboxEventRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.implementation.AppServiceImplementation;
import com.example.devforge.service.implementation.ServiceTeardown;
import com.example.devforge.template.TemplateAccess;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

class AppServiceRetryTest {

  private final JsonMapper jsonMapper = JsonMapper.builder().build();
  private final AppServiceRepository repository = mock(AppServiceRepository.class);
  private final ProvisioningJobRepository jobs = mock(ProvisioningJobRepository.class);
  private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
  private final GithubInstallationRepository installations =
      mock(GithubInstallationRepository.class);
  private final WorkspaceService workspaceService = mock(WorkspaceService.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final AppServiceImplementation service =
      new AppServiceImplementation(
          repository,
          mock(UserRepository.class),
          null,
          events,
          jobs,
          workspaceService,
          new com.example.devforge.demo.GithubDestinations(
              new com.example.devforge.demo.DemoProperties(false, 0, null, 0, null, 0),
              installations),
          mock(com.example.devforge.demo.DemoQuota.class),
          mock(ServiceBlueprintResolver.class),
          mock(TemplateAccess.class),
          mock(ServiceTeardown.class),
          outbox,
          jsonMapper,
          mock(AuditLog.class),
          mock(com.example.devforge.client.RepositoryExtrasResolver.class));

  private final UUID user = UUID.randomUUID();
  private final UUID serviceId = UUID.randomUUID();
  private final UUID oldJobId = UUID.randomUUID();
  private final Workspace workspace =
      Workspace.builder()
          .id(UUID.randomUUID())
          .type(WorkspaceType.ORGANIZATION)
          .name("acme")
          .build();
  private AppService appService;

  @BeforeEach
  void setUp() {
    when(workspaceService.requireRole(any(), any(), any()))
        .thenReturn(
            com.example.devforge.entity.WorkspaceMember.builder()
                .user(com.example.devforge.entity.User.builder().username("admin").build())
                .build());
    appService =
        AppService.builder()
            .id(serviceId)
            .name("billing")
            .workspace(workspace)
            .status(ServiceStatus.FAILED)
            .failureReason("git push failed")
            .build();
    when(repository.findById(serviceId)).thenReturn(Optional.of(appService));
    when(jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
            serviceId, ProvisioningAction.PROVISION))
        .thenReturn(Optional.of(ProvisioningJob.builder().id(oldJobId).build()));
    when(jobs.save(any()))
        .thenAnswer(
            inv -> {
              ProvisioningJob job = inv.getArgument(0);
              job.setId(UUID.randomUUID());
              return job;
            });
    ProvisionerClient.ProvisionRequest original =
        new ProvisionerClient.ProvisionRequest(
            4,
            oldJobId,
            serviceId,
            null,
            "billing",
            "spring_Boot_Maven",
            "2.0.0",
            "a".repeat(64),
            "com.acme.billing",
            "Billing",
            "Billing service",
            Map.of("JAVA_VERSION", "21"),
            Map.of("database", List.of("postgresql")),
            null,
            1L,
            "old-org",
            "Organization",
            "private",
            null,
            null);
    when(outbox.findFirstByJobIdOrderByCreatedAtDesc(oldJobId))
        .thenReturn(
            Optional.of(
                OutboxEvent.builder().payload(jsonMapper.writeValueAsString(original)).build()));
    when(installations.findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
            workspace.getId(), GithubInstallationStatus.ACTIVE))
        .thenReturn(
            Optional.of(
                GithubInstallation.builder()
                    .installationId(99L)
                    .accountLogin("acme")
                    .accountType(GithubAccountType.ORGANIZATION)
                    .build()));
  }

  @Test
  void retryRepublishesOriginalSelectionWithNewJobAndCurrentInstallation() {
    service.retryService(user, serviceId);

    verify(workspaceService).requireRole(workspace.getId(), user, WorkspaceRole.ADMIN);
    assertThat(appService.getStatus()).isEqualTo(ServiceStatus.CREATING);
    assertThat(appService.getFailureReason()).isNull();
    assertThat(appService.getRepositoryOwner()).isEqualTo("acme");

    ArgumentCaptor<ProvisioningJob> job = ArgumentCaptor.forClass(ProvisioningJob.class);
    verify(jobs).save(job.capture());
    assertThat(job.getValue().getStatus()).isEqualTo(ProvisioningStatus.PENDING);
    assertThat(job.getValue().getInstallationId()).isEqualTo(99L);

    ArgumentCaptor<ProvisionRequestedEvent> event =
        ArgumentCaptor.forClass(ProvisionRequestedEvent.class);
    verify(events).publishEvent(event.capture());
    ProvisionerClient.ProvisionRequest request = event.getValue().request();
    assertThat(request.contractVersion()).isEqualTo(ProvisionerClient.CONTRACT_VERSION);
    assertThat(request.jobId()).isEqualTo(job.getValue().getId()).isNotEqualTo(oldJobId);
    assertThat(request.templateName()).isEqualTo("spring_Boot_Maven");
    assertThat(request.features()).containsEntry("database", List.of("postgresql"));
    assertThat(request.installationId()).isEqualTo(99L);
    assertThat(request.ownerLogin()).isEqualTo("acme");
    assertThat(request.action()).isEqualTo("PROVISION");
  }

  @Test
  void onlyFailedServicesCanBeRetried() {
    appService.setStatus(ServiceStatus.PUSHED);

    assertThatThrownBy(() -> service.retryService(user, serviceId))
        .isInstanceOf(ConflictException.class);
    verifyNoInteractions(events);
  }

  @Test
  void retryRequiresAnActiveGithubConnection() {
    when(installations.findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(any(), any()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.retryService(user, serviceId))
        .isInstanceOf(GithubNotConnectedException.class);
    assertThat(appService.getStatus()).isEqualTo(ServiceStatus.FAILED);
    verifyNoInteractions(events);
  }

  @Test
  void retryWithoutStoredRequestIsRefused() {
    when(outbox.findFirstByJobIdOrderByCreatedAtDesc(oldJobId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.retryService(user, serviceId))
        .isInstanceOf(ConflictException.class);
    verifyNoInteractions(events);
  }
}
