package com.example.devforge.service.implementation;

import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditLog;
import com.example.devforge.audit.AuditLog.Target;
import com.example.devforge.audit.AuditResource;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.Application;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.live.ServiceChanged;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.ApplicationRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.service.KafkaService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaServiceImplementation implements KafkaService {

  private static final long SEND_TIMEOUT_SECONDS = 10;
  private static final Set<ProvisioningStatus> TERMINAL =
      Set.of(ProvisioningStatus.COMPLETED, ProvisioningStatus.FAILED, ProvisioningStatus.CANCELLED);

  private final KafkaTemplate<String, ProvisionerClient.ProvisionRequest> kafkaTemplate;
  private final AppServiceRepository appServiceRepository;
  private final ApplicationRepository applicationRepository;
  private final ProvisioningJobRepository provisioningJobRepository;
  private final ServiceTeardown serviceTeardown;
  private final ApplicationEventPublisher events;
  private final AuditLog audit;
  private final com.example.devforge.notification.Notifier notifier;

  @Override
  public void sendProvisionRequest(
      String topic, String key, ProvisionerClient.ProvisionRequest provisionRequest) {
    log.info(
        "Sending provision request to topic [{}] for service [{}] (ID: {}, job: {})",
        topic,
        provisionRequest.serviceName(),
        provisionRequest.serviceId(),
        provisionRequest.jobId());
    try {
      kafkaTemplate.send(topic, key, provisionRequest).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while sending provision request", e);
    } catch (ExecutionException | TimeoutException e) {
      throw new IllegalStateException("Kafka send failed: " + e.getMessage(), e);
    }
  }

  @KafkaListener(
      topics = "${devforge.kafka.topics.responseTopic}",
      groupId = "${devforge.kafka.group.id}")
  @Transactional
  public void listenProvisionResponse(ProvisionerClient.ProvisionResponse response) {
    log.info(
        "Received provisioning response for service ID [{}] (job: {}) with status [{}]",
        response.serviceId(),
        response.jobId(),
        response.status());

    if (response.serviceId() == null) {
      log.warn("Received response without serviceId: {}", response);
      return;
    }
    Optional<AppService> found = appServiceRepository.findById(response.serviceId());
    if (found.isEmpty()) {
      log.error("No service found in DB matching ID: {}", response.serviceId());
      return;
    }
    AppService service = found.get();
    Optional<ProvisioningJob> matchedJob = findJob(response);
    if (response.jobId() != null && matchedJob.isEmpty()) {
      log.warn(
          "Ignoring response for job {} that does not belong to service {}",
          response.jobId(),
          response.serviceId());
      return;
    }
    ProvisioningJob job =
        matchedJob.orElseGet(
            () ->
                ProvisioningJob.builder()
                    .service(service)
                    .attempt(1)
                    .startedAt(Instant.now())
                    .build());
    if (response.jobId() != null && TERMINAL.contains(job.getStatus())) {
      log.info("Ignoring duplicate response for finished job {}", job.getId());
      return;
    }
    events.publishEvent(
        new ServiceChanged(
            job.getId(),
            service.getId(),
            job.getApplication() != null ? job.getApplication().getId() : null));
    if (job.getAction() != ProvisioningAction.PROVISION) {
      completeTeardown(service, job, response);
      return;
    }
    if (job.getApplication() != null) {
      completeApplication(job, response);
      return;
    }
    if (service.getStatus() == ServiceStatus.DELETING) {
      completeProvisioningOfDeletedService(service, job, response);
      return;
    }
    if ("COMPLETED".equalsIgnoreCase(response.status())) {
      service.setStatus(ServiceStatus.PUSHED);
      service.setRepositoryUrl(response.repositoryUrl());
      service.setRepositoryId(response.repositoryId());
      service.setRepositoryWarnings(warnings(response));
      job.setStatus(ProvisioningStatus.COMPLETED);
    } else {
      service.setStatus(ServiceStatus.FAILED);
      service.setFailureReason(response.errorMessage());
      job.setStatus(ProvisioningStatus.FAILED);
      job.setErrorMessage(response.errorMessage());
    }
    job.setCompletedAt(Instant.now());
    provisioningJobRepository.save(job);
    appServiceRepository.save(service);
    boolean pushed = service.getStatus() == ServiceStatus.PUSHED;
    com.example.devforge.observability.DevForgeMetrics.provisioningFinishedAfterCommit(
        "service", pushed, job.getCreatedAt(), job.getCompletedAt());
    notifier.serviceFinished(service, pushed);
    audit.record(
        service.getWorkspace(),
        null,
        pushed ? AuditAction.SERVICE_PUSHED : AuditAction.SERVICE_FAILED,
        new Target(AuditResource.SERVICE, service.getId(), service.getName()),
        outcome(pushed, response));
    log.info(
        "Service [{}] updated to status [{}] with repo [{}]",
        service.getName(),
        service.getStatus(),
        service.getRepositoryUrl());
  }

  private void completeTeardown(
      AppService service, ProvisioningJob job, ProvisionerClient.ProvisionResponse response) {
    if ("COMPLETED".equalsIgnoreCase(response.status())) {
      removeService(service, job);
      log.info(
          "Service [{}] removed after {} of its repository", service.getName(), job.getAction());
      return;
    }
    job.setStatus(ProvisioningStatus.FAILED);
    job.setErrorMessage(response.errorMessage());
    job.setCompletedAt(Instant.now());
    service.setStatus(ServiceStatus.PUSHED);
    service.setDeleteMode(null);
    service.setFailureReason("Could not remove the repository: " + response.errorMessage());
    provisioningJobRepository.save(job);
    appServiceRepository.save(service);
    log.warn("Teardown of service [{}] failed: {}", service.getName(), response.errorMessage());
  }

  /**
   * The database removes a service's jobs with it, but the job loaded for this response is still
   * managed and would point at a deleted row, so Hibernate refuses to commit. Remove it first.
   */
  private void removeService(AppService service, ProvisioningJob job) {
    if (job.getId() != null) provisioningJobRepository.delete(job);
    appServiceRepository.delete(service);
  }

  private void completeProvisioningOfDeletedService(
      AppService service, ProvisioningJob job, ProvisionerClient.ProvisionResponse response) {
    job.setCompletedAt(Instant.now());
    if (!"COMPLETED".equalsIgnoreCase(response.status())) {
      removeService(service, job);
      log.info("Service [{}] deleted during provisioning, which then failed", service.getName());
      return;
    }
    job.setStatus(ProvisioningStatus.COMPLETED);
    provisioningJobRepository.save(job);
    service.setRepositoryUrl(response.repositoryUrl());
    service.setRepositoryId(response.repositoryId());
    ProvisioningAction mode =
        service.getDeleteMode() == null ? ProvisioningAction.ARCHIVE : service.getDeleteMode();
    try {
      serviceTeardown.enqueue(service, mode);
    } catch (ConflictException e) {
      service.setStatus(ServiceStatus.PUSHED);
      service.setDeleteMode(null);
      service.setFailureReason("Could not remove the repository: " + e.getMessage());
    }
    appServiceRepository.save(service);
  }

  private void completeApplication(
      ProvisioningJob job, ProvisionerClient.ProvisionResponse response) {
    Application application = job.getApplication();
    boolean completed = "COMPLETED".equalsIgnoreCase(response.status());
    application.setStatus(completed ? ServiceStatus.PUSHED : ServiceStatus.FAILED);
    if (completed) {
      application.setRepositoryUrl(response.repositoryUrl());
      application.setRepositoryId(response.repositoryId());
      job.setStatus(ProvisioningStatus.COMPLETED);
    } else {
      application.setFailureReason(response.errorMessage());
      job.setStatus(ProvisioningStatus.FAILED);
      job.setErrorMessage(response.errorMessage());
    }
    List<AppService> services =
        appServiceRepository.findAllByApplicationIdOrderByPort(application.getId());
    for (AppService service : services) {
      service.setStatus(application.getStatus());
      if (completed) {
        service.setRepositoryUrl(
            response.repositoryUrl() + "/tree/HEAD/services/" + service.getName());
        service.setRepositoryId(response.repositoryId());
        service.setRepositoryWarnings(warnings(response));
      } else {
        service.setFailureReason(response.errorMessage());
      }
    }
    job.setCompletedAt(Instant.now());
    provisioningJobRepository.save(job);
    applicationRepository.save(application);
    com.example.devforge.observability.DevForgeMetrics.provisioningFinishedAfterCommit(
        "application", completed, job.getCreatedAt(), job.getCompletedAt());
    appServiceRepository.saveAll(services);
    notifier.applicationFinished(application, completed);
    audit.record(
        application.getWorkspace(),
        null,
        completed ? AuditAction.APPLICATION_PUSHED : AuditAction.APPLICATION_FAILED,
        new Target(AuditResource.APPLICATION, application.getId(), application.getName()),
        outcome(completed, response));
    log.info(
        "Application [{}] updated to status [{}] with repo [{}]",
        application.getName(),
        application.getStatus(),
        application.getRepositoryUrl());
  }

  private static java.util.Map<String, String> outcome(
      boolean pushed, ProvisionerClient.ProvisionResponse response) {
    String value = pushed ? response.repositoryUrl() : response.errorMessage();
    if (value == null) return java.util.Map.of();
    if (value.length() > 500) value = value.substring(0, 500);
    return java.util.Map.of(pushed ? "repository" : "error", value);
  }

  private static String warnings(ProvisionerClient.ProvisionResponse response) {
    if (response.warnings() == null || response.warnings().isEmpty()) return null;
    String joined = String.join("\n", response.warnings());
    return joined.length() > 2000 ? joined.substring(0, 2000) : joined;
  }

  private Optional<ProvisioningJob> findJob(ProvisionerClient.ProvisionResponse response) {
    if (response.jobId() == null) {
      return provisioningJobRepository.findTopByServiceIdOrderByCreatedAtDesc(response.serviceId());
    }
    return provisioningJobRepository
        .findById(response.jobId())
        .filter(job -> job.getService().getId().equals(response.serviceId()));
  }
}
