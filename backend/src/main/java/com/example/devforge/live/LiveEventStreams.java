package com.example.devforge.live;

import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.repository.ProvisioningJobRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
@RequiredArgsConstructor
public class LiveEventStreams {

  private final LiveEventHub hub;
  private final ProvisioningJobRepository jobs;

  @Transactional(readOnly = true)
  public SseEmitter forService(UUID serviceId) {
    Optional<ProvisioningJob> job =
        jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
            serviceId, ProvisioningAction.PROVISION);
    return hub.subscribe(LiveEventHub.serviceKey(serviceId), snapshot(job, serviceId, null));
  }

  @Transactional(readOnly = true)
  public SseEmitter forApplication(UUID applicationId) {
    Optional<ProvisioningJob> job = jobs.findTopByApplicationIdOrderByCreatedAtDesc(applicationId);
    return hub.subscribe(
        LiveEventHub.applicationKey(applicationId), snapshot(job, null, applicationId));
  }

  private static LiveEvent snapshot(
      Optional<ProvisioningJob> job, UUID serviceId, UUID applicationId) {
    return new LiveEvent(
        job.map(ProvisioningJob::getId).orElse(null),
        serviceId,
        applicationId,
        job.map(ProvisioningJob::getProgressStage).orElse(null),
        Instant.now());
  }
}
