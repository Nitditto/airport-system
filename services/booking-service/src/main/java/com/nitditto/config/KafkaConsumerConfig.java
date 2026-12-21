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

import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;

/**
 * Consumer factory, deserializer (ErrorHandlingDeserializer + JsonDeserializer) và trusted packages do Spring Boot tạo
 * từ {@code spring.kafka.consumer.*} trong application.yaml; ở đây chỉ bổ sung error handler. Boot tự gắn bean
 * CommonErrorHandler vào listener container factory mặc định.
 *
 * <p>Message hết lượt thử lại (hoặc lỗi nghiệp vụ, payload không đọc được: không thử lại) chuyển sang topic
 * {@code <topic gốc><kafka.dead-letter-suffix>} kèm header lý do lỗi thay vì bị bỏ; xem lại bằng kafka-console-consumer.
 */
@Configuration
public class KafkaConsumerConfig {

  // DLT chỉ để lưu và tra cứu, không có consumer song song nên 1 partition là đủ.
  private static final int DLT_PARTITIONS = 1;
  private static final int DLT_REPLICAS = 1;

  @Value("${kafka.dead-letter-suffix:.dlt}")
  private String deadLetterSuffix;

  @Bean
  public CommonErrorHandler kafkaErrorHandler(final DefaultKafkaProducerFactory<String, Object> deadLetterProducerFactory) {
    // partition -1: để producer chọn theo key (bookingId), không phụ thuộc số partition của topic gốc.
    final DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
        new KafkaTemplate<>(deadLetterProducerFactory),
        (record, ex) -> new TopicPartition(record.topic() + this.deadLetterSuffix, -1));
    // Lỗi tạm thời (service khác down, timeout Feign...) thử lại 3 lần, cách nhau 2s. Lỗi nghiệp vụ thì thử lại cũng
    // vô ích nên không retry, nhưng vẫn vào DLT.
    final DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(2000L, 3L));
    handler.addNotRetryableExceptions(BusinessException.class, ResourceNotFoundException.class);
    return handler;
  }

  /**
   * Producer riêng cho DLT (không dùng chung kafkaTemplate của outbox): payload hỏng tới DLT dưới dạng byte gốc
   * (ErrorHandlingDeserializer giữ lại), event đọc được thì ghi lại JSON như producer gửi.
   */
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
  public KafkaAdmin.NewTopics deadLetterTopics(
      @Value("${kafka.topics.payment-transaction-succeeded}") final String paymentSucceeded,
      @Value("${kafka.topics.payment-transaction-failed}") final String paymentFailed,
      @Value("${kafka.topics.flight-instance-cancelled}") final String flightCancelled) {
    return new KafkaAdmin.NewTopics(List.of(paymentSucceeded, paymentFailed, flightCancelled).stream()
        .map(topic -> TopicBuilder.name(topic + this.deadLetterSuffix).partitions(DLT_PARTITIONS)
            .replicas(DLT_REPLICAS).build())
        .toArray(NewTopic[]::new));
  }
}
