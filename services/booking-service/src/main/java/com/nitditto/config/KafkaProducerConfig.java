package com.nitditto.config;

import java.util.HashMap;
import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JsonSerializer;

@Configuration
public class KafkaProducerConfig {

  // Producer sở hữu topic của mình. 3 partition để consumer chạy song song (spring.kafka.listener.concurrency=3);
  // key = bookingId nên thứ tự event của cùng một đối tượng vẫn được giữ.
  private static final int TOPIC_PARTITIONS = 3;
  // Broker hiện chỉ có 1 node; tăng lên khi chạy cluster.
  private static final int TOPIC_REPLICAS = 1;

  @Value("${spring.kafka.bootstrap-servers:${kafka.bootstrap-servers:localhost:9092}}")
  private String bootstrapServers;

  @Bean
  public ProducerFactory<String, Object> producerFactory() {
    Map<String, Object> config = new HashMap<>();
    config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
    config.put(ProducerConfig.ACKS_CONFIG, "all");
    config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
    // BookingOutboxRelay gửi trên thread scheduler: broker chết thì send() chỉ chặn tối đa 3s (mặc định 60s) rồi dòng
    // outbox giữ PENDING để lượt sau thử lại, scheduler không bị treo lâu.
    config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 3000);
    config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10000);
    config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30000);
    return new DefaultKafkaProducerFactory<>(config);
  }

  @Bean
  public KafkaTemplate<String, Object> kafkaTemplate() {
    return new KafkaTemplate<>(producerFactory());
  }

  @Bean
  public NewTopic bookingReservationConfirmedTopic(
      @Value("${kafka.topics.booking-reservation-confirmed}") final String topic) {
    return TopicBuilder.name(topic).partitions(TOPIC_PARTITIONS).replicas(TOPIC_REPLICAS).build();
  }

  @Bean
  public NewTopic bookingReservationCancelledTopic(
      @Value("${kafka.topics.booking-reservation-cancelled}") final String topic) {
    return TopicBuilder.name(topic).partitions(TOPIC_PARTITIONS).replicas(TOPIC_REPLICAS).build();
  }

  @Bean
  public NewTopic bookingReservationExpiredTopic(
      @Value("${kafka.topics.booking-reservation-expired}") final String topic) {
    return TopicBuilder.name(topic).partitions(TOPIC_PARTITIONS).replicas(TOPIC_REPLICAS).build();
  }
}
