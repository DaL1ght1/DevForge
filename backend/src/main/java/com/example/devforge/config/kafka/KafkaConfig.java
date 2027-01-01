package com.example.devforge.config.kafka;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

@Slf4j
@Configuration
@EnableConfigurationProperties(KafkaProperties.class)
@RequiredArgsConstructor
public class KafkaConfig {

  public static final String DLQ_SUFFIX = "-dlq";
  private static final int LISTENER_RETRIES = 3;

  private final KafkaProperties props;

  @Bean
  public NewTopic provisionRequestTopic() {
    return TopicBuilder.name(props.requestTopic())
        .partitions(props.partitions())
        .replicas(props.replicas())
        .build();
  }

  @Bean
  public NewTopic provisionResponseTopic() {
    return TopicBuilder.name(props.responseTopic())
        .partitions(props.partitions())
        .replicas(props.replicas())
        .build();
  }

  @Bean
  public NewTopic provisionProgressTopic() {
    return TopicBuilder.name(props.progressTopic())
        .partitions(props.partitions())
        .replicas(props.replicas())
        .build();
  }

  @Bean
  public NewTopic provisionRequestDeadLetterTopic() {
    return TopicBuilder.name(props.requestTopic() + DLQ_SUFFIX)
        .partitions(1)
        .replicas(props.replicas())
        .build();
  }

  @Bean
  public NewTopic provisionResponseDeadLetterTopic() {
    return TopicBuilder.name(props.responseTopic() + DLQ_SUFFIX)
        .partitions(1)
        .replicas(props.replicas())
        .build();
  }

  @Bean
  public DefaultErrorHandler kafkaErrorHandler(
      KafkaTemplate<Object, Object> template, ProducerFactory<Object, Object> producerFactory) {
    KafkaTemplate<String, byte[]> rawTemplate =
        new KafkaTemplate<>(
            new DefaultKafkaProducerFactory<>(
                producerFactory.getConfigurationProperties(),
                new StringSerializer(),
                new ByteArraySerializer()));
    Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
    templates.put(byte[].class, rawTemplate);
    templates.put(Object.class, template);

    DeadLetterPublishingRecoverer recoverer =
        new DeadLetterPublishingRecoverer(
            templates, (record, _) -> new TopicPartition(record.topic() + DLQ_SUFFIX, -1));

    ExponentialBackOff backOff = new ExponentialBackOff(500, 2.0);
    backOff.setMaxAttempts(LISTENER_RETRIES);
    return new DefaultErrorHandler(
        (record, ex) -> {
          log.error(
              "Sending record from {}-{}@{} (key {}) to the dead-letter topic after {} attempts",
              record.topic(),
              record.partition(),
              record.offset(),
              record.key(),
              LISTENER_RETRIES,
              ex);
          recoverer.accept(record, ex);
        },
        backOff);
  }
}
