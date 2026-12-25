package com.nitditto.event;

import com.nitditto.payload.event.PasswordResetRequestedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Gửi sau commit: token chưa lưu được thì không có email. Mất event chỉ log, người dùng xin link lại được. */
@Slf4j
@Component
public class PasswordResetEventProducer {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final String topic;

  public PasswordResetEventProducer(final KafkaTemplate<String, Object> kafkaTemplate,
      @Value("${kafka.topics.password-reset-requested}") final String topic) {
    this.kafkaTemplate = kafkaTemplate;
    this.topic = topic;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onPasswordResetRequested(final PasswordResetRequestedEvent event) {
    try {
      this.kafkaTemplate.send(this.topic, event.userId().toString(), event).whenComplete((result, ex) -> {
        if (ex != null) {
          log.error("Failed to publish PasswordResetRequestedEvent eventId={} userId={}", event.eventId(),
              event.userId(), ex);
        }
      });
    } catch (final RuntimeException ex) {
      log.error("Could not send PasswordResetRequestedEvent eventId={} userId={}: {}", event.eventId(), event.userId(),
          ex.getMessage(), ex);
    }
  }
}
