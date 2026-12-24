package com.nitditto.config;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Consumer factory và deserializer do Spring Boot tạo từ {@code spring.kafka.consumer.*}; ở đây chỉ thêm error handler.
 * Message hết lượt thử lại hoặc payload không đọc được chuyển sang {@code <topic><kafka.dead-letter-suffix>} thay vì bị bỏ.
 */
@Configuration
public class KafkaConsumerConfig {

  private static final int TOPIC_PARTITIONS = 3;
  private static final int DLT_PARTITIONS = 1;
  private static final int REPLICAS = 1;

  @Value("${kafka.dead-letter-suffix:.dlt}")
  private String deadLetterSuffix;

  @Bean
  public CommonErrorHandler kafkaErrorHandler(final DefaultKafkaProducerFactory<String, Object> deadLetterProducerFactory) {
    final DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
        new KafkaTemplate<>(deadLetterProducerFactory),
        (record, ex) -> new TopicPartition(record.topic() + this.deadLetterSuffix, -1));
    return new DefaultErrorHandler(recoverer, new FixedBackOff(2000L, 3L));
  }

  @Bean(destroyMethod = "destroy")
  public DefaultKafkaProducerFactory<String, Object> deadLetterProducerFactory(
      @Value("${spring.kafka.bootstrap-servers:${kafka.bootstrap-servers:localhost:9092}}") final String bootstrapServers) {
    final Map<String, Object> config = new HashMap<>();
    config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    config.put(ProducerConfig.ACKS_CONFIG, "all");
    final Map<Class<?>, Serializer<?>> byType = new LinkedHashMap<>();
    byType.put(byte[].class, new ByteArraySerializer());
    byType.put(Object.class, new JsonSerializer<>());
    return new DefaultKafkaProducerFactory<>(config, new StringSerializer(), new DelegatingByTypeSerializer(byType, true));
  }

  @Bean
  public KafkaAdmin.NewTopics auditTopics(@Value("${kafka.topics.audit-event-recorded}") final String topic) {
    return new KafkaAdmin.NewTopics(
        TopicBuilder.name(topic).partitions(TOPIC_PARTITIONS).replicas(REPLICAS).build(),
        TopicBuilder.name(topic + this.deadLetterSuffix).partitions(DLT_PARTITIONS).replicas(REPLICAS).build());
  }
}
