package com.example.devforge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.when;

import com.example.devforge.audit.AuditLog;
import com.example.devforge.client.ServiceBlueprintResolver;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.Application;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.entity.WorkspaceType;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.GithubInstallationRepository;
import com.example.devforge.repository.OutboxEventRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.AppServiceService.DeleteOutcome;
import com.example.devforge.service.implementation.AppServiceImplementation;
import com.example.devforge.service.implementation.ServiceTeardown;
import com.example.devforge.template.TemplateAccess;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

class AppServiceDeleteTest {

  private final AppServiceRepository repository = mock(AppServiceRepository.class);
  private final ProvisioningJobRepository jobs = mock(ProvisioningJobRepository.class);
  private final WorkspaceService workspaceService = mock(WorkspaceService.class);
  private final ServiceTeardown teardown = mock(ServiceTeardown.class);
  private final AppServiceImplementation service =
      new AppServiceImplementation(
          repository,
          mock(UserRepository.class),
          null,
          mock(ApplicationEventPublisher.class),
          jobs,
          workspaceService,
          new com.example.devforge.demo.GithubDestinations(
              new com.example.devforge.demo.DemoProperties(false, 0, null, 0, null, 0),
              mock(GithubInstallationRepository.class)),
          mock(com.example.devforge.demo.DemoQuota.class),
          mock(ServiceBlueprintResolver.class),
          mock(TemplateAccess.class),
          teardown,
          mock(OutboxEventRepository.class),
          JsonMapper.builder().build(),
          mock(AuditLog.class),
          mock(com.example.devforge.client.RepositoryExtrasResolver.class));

  private final UUID user = UUID.randomUUID();
  private final UUID serviceId = UUID.randomUUID();
  private final Workspace workspace =
      Workspace.builder().id(UUID.randomUUID()).type(WorkspaceType.PERSONAL).name("me").build();
  private AppService appService;

  @BeforeEach
  void setUp() {
    when(workspaceService.requireRole(any(), any(), any()))
        .thenReturn(
            com.example.devforge.entity.WorkspaceMember.builder()
                .user(com.example.devforge.entity.User.builder().username("admin").build())
                .build());
    appService = AppService.builder().id(serviceId).name("billing").workspace(workspace).build();
    when(repository.findById(serviceId)).thenReturn(Optional.of(appService));
  }

  @Test
  void pushedServiceQueuesArchiveByDefault() {
    appService.setStatus(ServiceStatus.PUSHED);
    appService.setRepositoryId(42L);

    assertThat(service.deleteService(user, serviceId, false)).isEqualTo(DeleteOutcome.QUEUED);

    verify(workspaceService).requireRole(workspace.getId(), user, WorkspaceRole.ADMIN);
    verify(teardown).enqueue(appService, ProvisioningAction.ARCHIVE);
    verify(repository, never()).deleteById(any());
  }

  @Test
  void permanentFlagQueuesDelete() {
    appService.setStatus(ServiceStatus.PUSHED);
    appService.setRepositoryId(42L);

    service.deleteService(user, serviceId, true);

    verify(teardown).enqueue(appService, ProvisioningAction.DELETE);
  }

  @Test
  void failedServiceWithoutRepositoryIsRemovedImmediately() {
    appService.setStatus(ServiceStatus.FAILED);

    assertThat(service.deleteService(user, serviceId, false)).isEqualTo(DeleteOutcome.REMOVED);

    verify(repository).deleteById(serviceId);
    verifyNoInteractions(teardown);
  }

  @Test
  void unclaimedProvisioningIsCancelledAndServiceRemoved() {
    appService.setStatus(ServiceStatus.CREATING);
    UUID jobId = UUID.randomUUID();
    when(jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
            serviceId, ProvisioningAction.PROVISION))
        .thenReturn(Optional.of(ProvisioningJob.builder().id(jobId).build()));
    when(jobs.cancelUnclaimed(eq(jobId), anyCollection(), eq(ProvisioningStatus.CANCELLED), any()))
        .thenReturn(1);

    assertThat(service.deleteService(user, serviceId, false)).isEqualTo(DeleteOutcome.REMOVED);

    verify(repository).deleteById(serviceId);
  }

  @Test
  void inFlightProvisioningIsMarkedForTeardownLater() {
    appService.setStatus(ServiceStatus.CREATING);
    when(jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
            serviceId, ProvisioningAction.PROVISION))
        .thenReturn(Optional.of(ProvisioningJob.builder().id(UUID.randomUUID()).build()));
    when(jobs.cancelUnclaimed(any(), anyCollection(), any(), any())).thenReturn(0);

    assertThat(service.deleteService(user, serviceId, true)).isEqualTo(DeleteOutcome.QUEUED);

    assertThat(appService.getStatus()).isEqualTo(ServiceStatus.DELETING);
    assertThat(appService.getDeleteMode()).isEqualTo(ProvisioningAction.DELETE);
    verify(repository).save(appService);
    verify(repository, never()).deleteById(any());
    verifyNoInteractions(teardown);
  }

  @Test
  void deletingTwiceIsIdempotent() {
    appService.setStatus(ServiceStatus.DELETING);

    assertThat(service.deleteService(user, serviceId, false)).isEqualTo(DeleteOutcome.QUEUED);

    verifyNoInteractions(teardown);
    verify(repository, never()).deleteById(any());
  }

  @Test
  void serviceInsideApplicationCannotBeDeletedAlone() {
    appService.setApplication(Application.builder().name("shop").build());

    assertThatThrownBy(() -> service.deleteService(user, serviceId, false))
        .isInstanceOf(ConflictException.class);
    verifyNoInteractions(teardown);
  }
}
