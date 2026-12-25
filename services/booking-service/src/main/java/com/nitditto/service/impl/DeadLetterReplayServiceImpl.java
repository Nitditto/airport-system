package com.nitditto.service.impl;

import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.DeadLetterReplayResponse;
import com.nitditto.payload.response.DeadLetterTopicResponse;
import com.nitditto.service.DeadLetterReplayService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class DeadLetterReplayServiceImpl implements DeadLetterReplayService {

  static final int MAX_PER_REPLAY = 500;
  private static final Duration POLL = Duration.ofMillis(500);
  private static final Duration DEADLINE = Duration.ofSeconds(15);
  private static final long SEND_TIMEOUT_SECONDS = 10;

  private final KafkaTemplate<String, Object> deadLetterTemplate;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final String bootstrapServers;
  private final String suffix;
  private final String groupId;
  private final List<String> topics;

  // Dùng chung producer của DLT (KafkaConsumerConfig): gửi lại nguyên byte của message như lúc nó vào DLT.
  @SuppressWarnings("checkstyle:ParameterNumber")
  public DeadLetterReplayServiceImpl(final DefaultKafkaProducerFactory<String, Object> deadLetterProducerFactory,
      final ApplicationEventPublisher eventPublisher, final Clock clock,
      @Value("${spring.kafka.bootstrap-servers:${kafka.bootstrap-servers:localhost:9092}}") final String bootstrapServers,
      @Value("${kafka.dead-letter-suffix:.dlt}") final String suffix,
      @Value("${spring.application.name}") final String applicationName,
      @Value("${kafka.topics.payment-transaction-succeeded}") final String paymentSucceeded,
      @Value("${kafka.topics.payment-transaction-failed}") final String paymentFailed,
      @Value("${kafka.topics.flight-instance-cancelled}") final String flightCancelled,
      @Value("${kafka.topics.flight-instance-rescheduled}") final String flightRescheduled,
      @Value("${kafka.topics.payment-refund-succeeded}") final String refundSucceeded) {
    this.deadLetterTemplate = new KafkaTemplate<>(deadLetterProducerFactory);
    this.eventPublisher = eventPublisher;
    this.clock = clock;
    this.bootstrapServers = bootstrapServers;
    this.suffix = suffix;
    this.groupId = applicationName + "-dlt-replay";
    this.topics = List.of(paymentSucceeded, paymentFailed, flightCancelled, flightRescheduled, refundSucceeded);
  }

  @Override
  public List<DeadLetterTopicResponse> summary() {
    try (Consumer<byte[], byte[]> consumer = this.consumer()) {
      return this.topics.stream()
          .map(topic -> new DeadLetterTopicResponse(topic, topic + this.suffix, waiting(consumer, this.partitions(
              consumer, topic + this.suffix))))
          .toList();
    }
  }

  @Override
  public DeadLetterReplayResponse replay(final String topic, final int max, final UUID actorId) {
    if (!this.topics.contains(topic)) {
      throw new BusinessException("Unknown topic " + topic + "; allowed: " + this.topics);
    }
    if (max < 1 || max > MAX_PER_REPLAY) {
      throw new BusinessException("max must be between 1 and " + MAX_PER_REPLAY);
    }
    try (Consumer<byte[], byte[]> consumer = this.consumer()) {
      final List<TopicPartition> partitions = this.partitions(consumer, topic + this.suffix);
      consumer.assign(partitions);
      final Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
      this.seekToCommitted(consumer, partitions);
      final Map<TopicPartition, OffsetAndMetadata> done = new HashMap<>();
      int replayed = 0;
      final long deadline = System.nanoTime() + DEADLINE.toNanos();
      while (replayed < max && behind(consumer, end) && System.nanoTime() < deadline) {
        for (final ConsumerRecord<byte[], byte[]> rec : consumer.poll(POLL)) {
          final TopicPartition partition = new TopicPartition(rec.topic(), rec.partition());
          if (replayed >= max) {
            break;
          }
          if (rec.offset() >= end.get(partition)) {
            continue;
          }
          this.republish(topic, rec);
          done.put(partition, new OffsetAndMetadata(rec.offset() + 1));
          replayed++;
        }
        // Commit sau mỗi lượt poll: dừng giữa chừng (timeout, lỗi gửi) thì lần sau không gửi lại phần đã gửi.
        if (!done.isEmpty()) {
          consumer.commitSync(done);
        }
      }
      log.info("Replayed {} message(s) from {}{} to {} by admin {}", replayed, topic, this.suffix, topic, actorId);
      final long remaining = waiting(consumer, partitions);
      if (replayed > 0) {
        this.eventPublisher.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
            "DEAD_LETTER_REPLAYED", "KAFKA_TOPIC", null, null,
            Map.of("topic", topic, "replayed", String.valueOf(replayed), "remaining", String.valueOf(remaining))));
      }
      return new DeadLetterReplayResponse(topic, replayed, remaining);
    }
  }

  // Bỏ header lý do lỗi của DLT, giữ header gốc (vd. __TypeId__ mà JsonDeserializer cần để đọc event).
  private void republish(final String topic, final ConsumerRecord<byte[], byte[]> rec) {
    final String key = rec.key() == null ? null : new String(rec.key(), StandardCharsets.UTF_8);
    final ProducerRecord<String, Object> out = new ProducerRecord<>(topic, null, key, rec.value());
    for (final Header header : rec.headers()) {
      if (!header.key().startsWith(KafkaHeaders.PREFIX + "dlt-")) {
        out.headers().add(header);
      }
    }
    try {
      this.deadLetterTemplate.send(out).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (final InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException("Replay interrupted");
    } catch (final ExecutionException | TimeoutException ex) {
      log.warn("Could not replay {} offset {} to {}: {}", rec.topic(), rec.offset(), topic, ex.getMessage());
      throw new BusinessException("Kafka did not accept the replayed message; try again later");
    }
  }

  private Consumer<byte[], byte[]> consumer() {
    final Map<String, Object> config = new HashMap<>();
    config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, this.bootstrapServers);
    config.put(ConsumerConfig.GROUP_ID_CONFIG, this.groupId);
    config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
    config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    return new KafkaConsumer<>(config, new ByteArrayDeserializer(), new ByteArrayDeserializer());
  }

  private List<TopicPartition> partitions(final Consumer<byte[], byte[]> consumer, final String deadLetterTopic) {
    return consumer.partitionsFor(deadLetterTopic).stream()
        .map(info -> new TopicPartition(info.topic(), info.partition()))
        .toList();
  }

  private void seekToCommitted(final Consumer<byte[], byte[]> consumer, final List<TopicPartition> partitions) {
    final Map<TopicPartition, OffsetAndMetadata> committed = consumer.committed(new HashSet<>(partitions));
    final Map<TopicPartition, Long> beginning = consumer.beginningOffsets(partitions);
    for (final TopicPartition partition : partitions) {
      final OffsetAndMetadata offset = committed.get(partition);
      consumer.seek(partition, offset == null ? beginning.get(partition)
          : Math.max(offset.offset(), beginning.get(partition)));
    }
  }

  private static boolean behind(final Consumer<byte[], byte[]> consumer, final Map<TopicPartition, Long> end) {
    return end.entrySet().stream().anyMatch(entry -> consumer.position(entry.getKey()) < entry.getValue());
  }

  private static long waiting(final Consumer<byte[], byte[]> consumer, final List<TopicPartition> partitions) {
    final Map<TopicPartition, OffsetAndMetadata> committed = consumer.committed(new HashSet<>(partitions));
    final Map<TopicPartition, Long> beginning = consumer.beginningOffsets(partitions);
    final Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
    long total = 0;
    for (final TopicPartition partition : partitions) {
      final OffsetAndMetadata offset = committed.get(partition);
      final long from = offset == null ? beginning.get(partition) : Math.max(offset.offset(), beginning.get(partition));
      total += Math.max(0, end.get(partition) - from);
    }
    return total;
  }
}
