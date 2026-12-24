package com.nitditto.event;

import com.nitditto.payload.event.AuditEvent;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Đẩy AuditEvent lên Kafka SAU KHI transaction của thao tác commit: thao tác rollback thì không để lại dòng nhật ký.
 * Mất event do Kafka lỗi thì chỉ log (nhật ký là phụ, không làm hỏng thao tác của admin đã commit).
 */
@Slf4j
@Component
public class AuditEventProducer {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final String topic;

  public AuditEventProducer(final KafkaTemplate<String, Object> kafkaTemplate,
      @Value("${kafka.topics.audit-event-recorded}") final String topic) {
    this.kafkaTemplate = kafkaTemplate;
    this.topic = topic;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onAuditEvent(final AuditEvent event) {
    final String key = Objects.toString(event.resourceId(), event.eventId().toString());
    try {
      this.kafkaTemplate.send(this.topic, key, event).whenComplete((result, ex) -> {
        if (ex != null) {
          log.error("Failed to publish AuditEvent eventId={} action={}", event.eventId(), event.action(), ex);
        }
      });
    } catch (final RuntimeException ex) {
      log.error("Could not send AuditEvent eventId={} action={}: {}", event.eventId(), event.action(), ex.getMessage(),
          ex);
    }
  }
}
