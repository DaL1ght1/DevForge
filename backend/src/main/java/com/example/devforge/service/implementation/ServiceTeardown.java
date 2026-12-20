package com.example.devforge.service.implementation;

import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.dto.ProvisionRequestedEvent;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.GithubAccountType;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.GithubInstallationStatus;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.repository.GithubInstallationRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ServiceTeardown {

  private final ProvisioningJobRepository jobs;
  private final GithubInstallationRepository installations;
  private final ApplicationEventPublisher eventPublisher;

  public void enqueue(AppService service, ProvisioningAction mode) {
    if (mode == ProvisioningAction.PROVISION) {
      throw new IllegalArgumentException("Teardown mode must be ARCHIVE or DELETE");
    }
    if (service.getRepositoryId() == null) {
      throw new IllegalStateException("Service " + service.getId() + " has no repository");
    }
    GithubInstallation installation = installationFor(service);

    ProvisioningJob job =
        jobs.save(
            ProvisioningJob.builder()
                .service(service)
                .action(mode)
                .status(ProvisioningStatus.PENDING)
                .installationId(installation.getInstallationId())
                .repositoryId(service.getRepositoryId())
                .build());
    service.setStatus(ServiceStatus.DELETING);
    service.setDeleteMode(mode);

    eventPublisher.publishEvent(
        new ProvisionRequestedEvent(
            new ProvisionerClient.ProvisionRequest(
                ProvisionerClient.CONTRACT_VERSION,
                job.getId(),
                service.getId(),
                null,
                service.getName(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                installation.getInstallationId(),
                installation.getAccountLogin(),
                installation.getAccountType() == GithubAccountType.ORGANIZATION
                    ? "Organization"
                    : "User",
                null,
                mode.name(),
                service.getRepositoryId())));
    log.info("Queued {} of repository for service {} (job {})", mode, service.getId(), job.getId());
  }

  private GithubInstallation installationFor(AppService service) {
    Long installationId =
        jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
                service.getId(), ProvisioningAction.PROVISION)
            .map(ProvisioningJob::getInstallationId)
            .orElse(null);
    if (installationId == null) {
      throw new ConflictException("No GitHub installation is recorded for this service");
    }
    return installations
        .findByInstallationId(installationId)
        .filter(i -> i.getStatus() == GithubInstallationStatus.ACTIVE)
        .filter(i -> i.getWorkspace().getId().equals(service.getWorkspace().getId()))
        .orElseThrow(
            () ->
                new ConflictException(
                    "The GitHub connection that created this repository is no longer active."
                        + " Reconnect GitHub to remove the repository."));
  }
}
