package com.nitditto.config;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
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
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Consumer/deserializer do Spring Boot tạo từ {@code spring.kafka.consumer.*}; ở đây thêm xử lý lỗi: thử lại theo
 * {@code notification.retry.*}, hết lượt (hoặc payload không đọc được, không thử lại) thì chuyển message sang topic
 * {@code <topic gốc><kafka.dead-letter-suffix>} kèm header lý do lỗi, thay vì bỏ qua.
 */
@Configuration
public class KafkaConsumerConfig {

  // DLT chỉ để lưu và tra cứu, không có consumer song song nên 1 partition là đủ.
  private static final int DLT_PARTITIONS = 1;
  private static final int DLT_REPLICAS = 1;

  @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
  private String bootstrapServers;

  @Value("${kafka.dead-letter-suffix}")
  private String deadLetterSuffix;

  @Bean
  public CommonErrorHandler kafkaErrorHandler(final KafkaTemplate<String, Object> deadLetterTemplate,
      @Value("${notification.retry.interval-ms}") final long intervalMs,
      @Value("${notification.retry.max-retries}") final long maxRetries) {
    // partition -1: để producer chọn theo key (bookingId), không phụ thuộc số partition của topic gốc.
    final DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(deadLetterTemplate,
        (record, ex) -> new TopicPartition(record.topic() + this.deadLetterSuffix, -1));
    return new DefaultErrorHandler(recoverer, new FixedBackOff(intervalMs, maxRetries));
  }

  /**
   * Payload hỏng tới DLT dưới dạng byte gốc (ErrorHandlingDeserializer giữ lại), event đọc được thì ghi lại JSON như
   * producer gửi.
   */
  @Bean
  public KafkaTemplate<String, Object> deadLetterTemplate() {
    final Map<String, Object> config = new HashMap<>();
    config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, this.bootstrapServers);
    config.put(ProducerConfig.ACKS_CONFIG, "all");
    final Map<Class<?>, Serializer<?>> byType = new LinkedHashMap<>();
    byType.put(byte[].class, new ByteArraySerializer());
    byType.put(Object.class, new JsonSerializer<>());
    return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(config, new StringSerializer(),
        new DelegatingByTypeSerializer(byType, true)));
  }

  @Bean
  public KafkaAdmin.NewTopics deadLetterTopics(
      @Value("${kafka.topics.booking-reservation-confirmed}") final String confirmed,
      @Value("${kafka.topics.booking-reservation-cancelled}") final String cancelled,
      @Value("${kafka.topics.booking-reservation-expired}") final String expired) {
    return new KafkaAdmin.NewTopics(List.of(confirmed, cancelled, expired).stream()
        .map(topic -> TopicBuilder.name(topic + this.deadLetterSuffix).partitions(DLT_PARTITIONS)
            .replicas(DLT_REPLICAS).build())
        .toArray(NewTopic[]::new));
  }
}
