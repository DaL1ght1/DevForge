package com.example.devforge.live;

import com.example.devforge.config.kafka.KafkaProperties;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.repository.ProvisioningJobRepository;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
public class LiveEventBridge {

  private static final List<ProvisioningStatus> ACTIVE =
      List.of(ProvisioningStatus.PENDING, ProvisioningStatus.GENERATING);

  private final LiveEventHub hub;
  private final ProvisioningJobRepository jobs;
  private final JsonMapper jsonMapper;
  private final KafkaTemplate<String, String> liveEventTemplate;
  private final KafkaProperties topics;

  public LiveEventBridge(
      LiveEventHub hub,
      ProvisioningJobRepository jobs,
      JsonMapper jsonMapper,
      ProducerFactory<?, ?> producerFactory,
      KafkaProperties topics) {
    this.hub = hub;
    this.jobs = jobs;
    this.jsonMapper = jsonMapper;
    this.topics = topics;
    this.liveEventTemplate =
        new KafkaTemplate<>(
            new DefaultKafkaProducerFactory<>(
                producerFactory.getConfigurationProperties(),
                new StringSerializer(),
                new StringSerializer()));
  }

  @KafkaListener(
      topics = "${devforge.kafka.topics.progressTopic}",
      groupId = "#{'${devforge.kafka.group.id}-live-' + T(java.util.UUID).randomUUID()}",
      containerFactory = "liveEventListenerFactory")
  public void onProgress(String payload) {
    LiveEvent event;
    try {
      event = jsonMapper.readValue(payload, LiveEvent.class);
    } catch (JacksonException e) {
      log.warn("Ignoring unreadable progress event: {}", e.getOriginalMessage());
      return;
    }
    if (event.jobId() != null) {
      ProgressStage.parse(event.stage())
          .ifPresent(
              stage -> jobs.advanceProgress(event.jobId(), stage.name(), stage.rank(), ACTIVE));
    }
    hub.publish(event);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onServiceChanged(ServiceChanged changed) {
    LiveEvent event =
        new LiveEvent(
            changed.jobId(),
            changed.serviceId(),
            changed.applicationId(),
            LiveEvent.UPDATED,
            Instant.now());
    String key = String.valueOf(changed.jobId() != null ? changed.jobId() : changed.serviceId());
    liveEventTemplate
        .send(topics.progressTopic(), key, jsonMapper.writeValueAsString(event))
        .whenComplete(
            (_, error) -> {
              if (error != null) {
                log.warn("Could not broadcast update for {}: {}", key, error.getMessage());
                hub.publish(event);
              }
            });
  }
}
