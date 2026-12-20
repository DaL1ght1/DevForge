package com.example.devforge.live;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.CommonLoggingErrorHandler;

@Configuration
public class LiveEventConfig {

  @Bean
  public ConcurrentKafkaListenerContainerFactory<String, String> liveEventListenerFactory(
      ConsumerFactory<?, ?> consumerFactory) {
    Map<String, Object> config = new HashMap<>(consumerFactory.getConfigurationProperties());
    config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
    config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, true);
    ConcurrentKafkaListenerContainerFactory<String, String> factory =
        new ConcurrentKafkaListenerContainerFactory<>();
    factory.setConsumerFactory(
        new DefaultKafkaConsumerFactory<>(
            config, new StringDeserializer(), new StringDeserializer()));
    factory.setConcurrency(1);
    factory.setCommonErrorHandler(new CommonLoggingErrorHandler());
    return factory;
  }
}
