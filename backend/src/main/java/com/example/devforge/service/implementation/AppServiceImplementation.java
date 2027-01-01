package com.example.devforge.service.implementation;

import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditLog;
import com.example.devforge.audit.AuditLog.Target;
import com.example.devforge.audit.AuditResource;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.client.ServiceBlueprintResolver;
import com.example.devforge.client.ServiceBlueprintResolver.Blueprint;
import com.example.devforge.client.model.TemplateContext;
import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.dto.ProvisionRequestedEvent;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.GithubAccountType;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.GithubInstallationStatus;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.AppServiceNotFoundException;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.GithubNotConnectedException;
import com.example.devforge.exception.UserNotFoundException;
import com.example.devforge.exception.WorkspaceNotFoundException;
import com.example.devforge.mapper.AppServiceMapper;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.GithubInstallationRepository;
import com.example.devforge.repository.OutboxEventRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.AppServiceService;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.template.TemplateAccess;
import com.example.devforge.template.TemplateSelectionResolver.ResolvedSelection;
import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Slf4j
@RequiredArgsConstructor
public class AppServiceImplementation implements AppServiceService {

  private final AppServiceRepository appServiceRepository;
  private final UserRepository userRepository;
  private final AppServiceMapper appServiceMapper;
  private final ApplicationEventPublisher eventPublisher;
  private final ProvisioningJobRepository provisioningJobRepository;
  private final WorkspaceService workspaceService;
  private final GithubInstallationRepository githubInstallationRepository;
  private final ServiceBlueprintResolver blueprints;
  private final TemplateAccess templateAccess;
  private final ServiceTeardown serviceTeardown;
  private final OutboxEventRepository outboxEvents;
  private final JsonMapper jsonMapper;
  private final AuditLog audit;
  private final com.example.devforge.client.RepositoryExtrasResolver repositoryExtras;

  @Override
  @Transactional
  public AppService createService(UUID userKeycloakId, AppServiceCreationDto appServiceDto) {
    Blueprint blueprint = blueprints.resolve(appServiceDto);
    TemplateVersion templateVersion = blueprint.templateVersion();
    ResolvedSelection selection = blueprint.selection();
    log.info("Provisioning service with template: {}", templateVersion.getTemplate().getName());
    User user =
        userRepository
            .findByKeycloakId(userKeycloakId)
            .orElseThrow(
                () ->
                    new UserNotFoundException("User not found with KeycloakId " + userKeycloakId));
    Workspace workspace =
        appServiceDto.workspaceId() == null
            ? workspaceService.getOrCreatePersonal(user)
            : workspaceService
                .requireRole(appServiceDto.workspaceId(), userKeycloakId, WorkspaceRole.ADMIN)
                .getWorkspace();
    templateAccess.requireUsableIn(templateVersion, workspace);
    if (appServiceRepository.existsByWorkspaceIdAndName(workspace.getId(), appServiceDto.name())) {
      throw new ConflictException(
          "A service named " + appServiceDto.name() + " already exists in this workspace");
    }
    // The destination comes only from a verified, active installation linked to the workspace.
    GithubInstallation installation =
        githubInstallationRepository
            .findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
                workspace.getId(), GithubInstallationStatus.ACTIVE)
            .orElseThrow(
                () ->
                    new GithubNotConnectedException(
                        "Connect a GitHub account to this workspace before creating services"));

    AppService service = appServiceMapper.toEntity(appServiceDto);
    service.setOwner(user);
    service.setWorkspace(workspace);
    service.setTemplateVersion(templateVersion);
    service.setSelection(jsonMapper.writeValueAsString(selection));
    service.setStatus(ServiceStatus.CREATING);
    service.setRepositoryOwner(installation.getAccountLogin());
    AppService saved = appServiceRepository.save(service);
    ProvisioningJob job =
        provisioningJobRepository.save(
            ProvisioningJob.builder()
                .service(saved)
                .status(ProvisioningStatus.PENDING)
                .installationId(installation.getInstallationId())
                .build());
    TemplateContext ctx = blueprint.context();

    ProvisionerClient.ProvisionRequest provRequest =
        new ProvisionerClient.ProvisionRequest(
            ProvisionerClient.CONTRACT_VERSION,
            job.getId(),
            saved.getId(),
            null,
            ctx.serviceName(),
            templateVersion.getTemplate().getStableKey(),
            templateVersion.getVersion(),
            templateVersion.getArtifactDigest(),
            ctx.packageName(),
            ctx.className(),
            ctx.description(),
            selection.variables(),
            selection.features(),
            null,
            installation.getInstallationId(),
            installation.getAccountLogin(),
            installation.getAccountType() == GithubAccountType.ORGANIZATION
                ? "Organization"
                : "User",
            repositoryOptions(appServiceDto).visibilityOrDefault(),
            ProvisioningAction.PROVISION.name(),
            null,
            repositoryExtras.resolve(appServiceDto.repository(), workspace.getId()));
    eventPublisher.publishEvent(new ProvisionRequestedEvent(provRequest));
    audit.record(
        workspace,
        user,
        AuditAction.SERVICE_CREATED,
        new Target(AuditResource.SERVICE, saved.getId(), saved.getName()),
        java.util.Map.of(
            "template",
            templateVersion.getTemplate().getName(),
            "version",
            templateVersion.getVersion()));
    log.info(
        "Service {} saved with id {}, provisioning requested", ctx.serviceName(), saved.getId());
    return saved;
  }

  @Override
  public Page<AppService> listServices(
      UUID keycloakId, boolean admin, UUID workspaceId, int page, int size) {
    Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
    if (workspaceId != null) {
      if (!admin) {
        workspaceService.requireRole(workspaceId, keycloakId, WorkspaceRole.MEMBER);
      }
      return appServiceRepository.findAllByWorkspaceId(workspaceId, pageable);
    }
    return admin
        ? appServiceRepository.findAll(pageable)
        : appServiceRepository.findAllVisibleToMember(keycloakId, pageable);
  }

  @Override
  public AppService getService(UUID id, UUID keycloakId, boolean admin) {
    return (admin
            ? appServiceRepository.findById(id)
            : appServiceRepository.findByIdVisibleToMember(id, keycloakId))
        .orElseThrow(() -> new AppServiceNotFoundException(id));
  }

  @Override
  @Transactional
  public AppService retryService(UUID userKeycloakId, UUID serviceId) {
    AppService service =
        appServiceRepository
            .findById(serviceId)
            .orElseThrow(() -> new AppServiceNotFoundException(serviceId));
    User actor;
    try {
      actor =
          workspaceService
              .requireRole(service.getWorkspace().getId(), userKeycloakId, WorkspaceRole.ADMIN)
              .getUser();
    } catch (WorkspaceNotFoundException e) {
      throw new AppServiceNotFoundException(serviceId);
    }
    if (service.getStatus() != ServiceStatus.FAILED || service.getRepositoryId() != null) {
      throw new ConflictException("Only failed services without a repository can be retried");
    }
    if (service.getApplication() != null) {
      throw new ConflictException("Services that belong to an application cannot be retried alone");
    }
    ProvisionerClient.ProvisionRequest previous =
        provisioningJobRepository
            .findTopByServiceIdAndActionOrderByCreatedAtDesc(
                serviceId, ProvisioningAction.PROVISION)
            .flatMap(job -> outboxEvents.findFirstByJobIdOrderByCreatedAtDesc(job.getId()))
            .map(
                event ->
                    jsonMapper.readValue(
                        event.getPayload(), ProvisionerClient.ProvisionRequest.class))
            .orElseThrow(
                () -> new ConflictException("The original provisioning request is not available"));
    GithubInstallation installation =
        githubInstallationRepository
            .findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
                service.getWorkspace().getId(), GithubInstallationStatus.ACTIVE)
            .orElseThrow(
                () ->
                    new GithubNotConnectedException(
                        "Connect a GitHub account to this workspace before retrying"));

    ProvisioningJob job =
        provisioningJobRepository.save(
            ProvisioningJob.builder()
                .service(service)
                .status(ProvisioningStatus.PENDING)
                .installationId(installation.getInstallationId())
                .build());
    service.setStatus(ServiceStatus.CREATING);
    service.setFailureReason(null);
    service.setRepositoryOwner(installation.getAccountLogin());
    appServiceRepository.save(service);

    eventPublisher.publishEvent(
        new ProvisionRequestedEvent(
            new ProvisionerClient.ProvisionRequest(
                ProvisionerClient.CONTRACT_VERSION,
                job.getId(),
                service.getId(),
                null,
                previous.serviceName(),
                previous.templateName(),
                previous.templateVersion(),
                previous.artifactDigest(),
                previous.packageName(),
                previous.className(),
                previous.description(),
                previous.variables(),
                previous.features(),
                null,
                installation.getInstallationId(),
                installation.getAccountLogin(),
                installation.getAccountType() == GithubAccountType.ORGANIZATION
                    ? "Organization"
                    : "User",
                previous.visibility(),
                ProvisioningAction.PROVISION.name(),
                null,
                previous.extras())));
    audit.record(
        service.getWorkspace(),
        actor,
        AuditAction.SERVICE_RETRIED,
        new Target(AuditResource.SERVICE, service.getId(), service.getName()));
    log.info("Retrying provisioning of service {} with job {}", serviceId, job.getId());
    return service;
  }

  @Override
  @Transactional
  public DeleteOutcome deleteService(UUID userKeycloakId, UUID serviceId, boolean permanent) {
    AppService service =
        appServiceRepository
            .findById(serviceId)
            .orElseThrow(() -> new AppServiceNotFoundException(serviceId));
    User actor;
    try {
      actor =
          workspaceService
              .requireRole(service.getWorkspace().getId(), userKeycloakId, WorkspaceRole.ADMIN)
              .getUser();
    } catch (WorkspaceNotFoundException e) {
      throw new AppServiceNotFoundException(serviceId);
    }
    if (service.getApplication() != null) {
      throw new ConflictException(
          "This service shares its repository with application "
              + service.getApplication().getName()
              + " and cannot be deleted on its own");
    }
    if (service.getStatus() == ServiceStatus.DELETING) {
      return DeleteOutcome.QUEUED;
    }
    ProvisioningAction mode = permanent ? ProvisioningAction.DELETE : ProvisioningAction.ARCHIVE;
    audit.record(
        service.getWorkspace(),
        actor,
        AuditAction.SERVICE_DELETED,
        new Target(AuditResource.SERVICE, service.getId(), service.getName()),
        java.util.Map.of(
            "repository",
            service.getRepositoryId() == null ? "none" : permanent ? "deleted" : "archived"));

    if (service.getRepositoryId() != null) {
      serviceTeardown.enqueue(service, mode);
      appServiceRepository.save(service);
      return DeleteOutcome.QUEUED;
    }

    if (service.getStatus() == ServiceStatus.CREATING && !cancelProvisioning(serviceId)) {
      AppService inFlight = appServiceRepository.findById(serviceId).orElseThrow();
      inFlight.setStatus(ServiceStatus.DELETING);
      inFlight.setDeleteMode(mode);
      appServiceRepository.save(inFlight);
      log.info("Service {} is being provisioned; its repository will be removed after", serviceId);
      return DeleteOutcome.QUEUED;
    }

    appServiceRepository.deleteById(serviceId);
    return DeleteOutcome.REMOVED;
  }

  private boolean cancelProvisioning(UUID serviceId) {
    return provisioningJobRepository
        .findTopByServiceIdAndActionOrderByCreatedAtDesc(serviceId, ProvisioningAction.PROVISION)
        .map(
            job ->
                provisioningJobRepository.cancelUnclaimed(
                        job.getId(),
                        EnumSet.of(ProvisioningStatus.PENDING, ProvisioningStatus.GENERATING),
                        ProvisioningStatus.CANCELLED,
                        Instant.now())
                    == 1)
        .orElse(true);
  }

  private static com.example.devforge.dto.RepositoryOptions repositoryOptions(
      AppServiceCreationDto dto) {
    return dto.repository() != null
        ? dto.repository()
        : new com.example.devforge.dto.RepositoryOptions(null, null, false, null, null, false);
  }
}
