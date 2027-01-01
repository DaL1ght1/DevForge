package com.example.devforge.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.config.kafka.KafkaProperties;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.entity.OutboxEvent;
import com.example.devforge.outbox.ProvisioningOutboxRelay;
import com.example.devforge.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TracePropagationIntegrationTest {

  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String PARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";

  @MockitoBean KeycloakAdminClient keycloakAdminClient;

  @Autowired OutboxEventRepository outbox;
  @Autowired ProvisioningOutboxRelay relay;
  @Autowired KafkaProperties kafkaProperties;
  @Autowired KafkaContainer kafka;
  @Autowired JsonMapper jsonMapper;

  @Test
  void theRelayContinuesTheTraceOfTheRequestThatQueuedTheJob() {
    String key = UUID.randomUUID().toString();
    outbox.saveAndFlush(
        OutboxEvent.builder()
            .topic(kafkaProperties.requestTopic())
            .messageKey(key)
            .payload(jsonMapper.writeValueAsString(request()))
            .traceParent(PARENT)
            .build());

    try (KafkaConsumer<String, String> consumer = consumer(kafkaProperties.requestTopic())) {
      relay.drain();
      ConsumerRecord<String, String> record = poll(consumer, key);

      assertThat(record).as("the relay should publish the queued request").isNotNull();
      Header header = record.headers().lastHeader("traceparent");
      assertThat(header).as("the record should carry a traceparent header").isNotNull();
      String traceparent = new String(header.value(), StandardCharsets.UTF_8);
      assertThat(traceparent).startsWith("00-" + TRACE_ID + "-").endsWith("-01");
      assertThat(traceparent).isNotEqualTo(PARENT);
    }
  }

  @Test
  void captureAndRestoreRoundTrip() {
    assertThat(TraceContext.capture()).isNull();
    String seen = TraceContext.within(PARENT, TraceContext::capture);
    assertThat(seen).isEqualTo(PARENT);
    assertThat(TraceContext.within("not-a-traceparent", TraceContext::capture)).isNull();
    assertThat(TraceContext.capture()).isNull();
  }

  private ProvisionerClient.ProvisionRequest request() {
    return new ProvisionerClient.ProvisionRequest(
        ProvisionerClient.CONTRACT_VERSION,
        null,
        UUID.randomUUID(),
        null,
        "traced",
        "spring",
        "1.0.0",
        null,
        "com.devforge.traced",
        "Traced",
        null,
        null,
        null,
        null,
        1L,
        "acme",
        "Organization",
        "private",
        "PROVISION",
        null);
  }

  private KafkaConsumer<String, String> consumer(String topic) {
    Map<String, Object> config =
        Map.of(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config);
    List<TopicPartition> partitions =
        consumer.partitionsFor(topic).stream()
            .map(info -> new TopicPartition(info.topic(), info.partition()))
            .toList();
    consumer.assign(partitions);
    consumer.seekToEnd(partitions);
    partitions.forEach(consumer::position);
    return consumer;
  }

  private ConsumerRecord<String, String> poll(KafkaConsumer<String, String> consumer, String key) {
    long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
    while (System.nanoTime() < deadline) {
      for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(200))) {
        if (key.equals(record.key())) return record;
      }
    }
    return null;
  }
}
