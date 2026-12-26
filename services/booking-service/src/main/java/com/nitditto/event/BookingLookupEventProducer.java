package com.nitditto.event;

import com.nitditto.payload.event.BookingLookupRequestedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Gửi sau commit: token chưa lưu được thì không có email. Mất event chỉ log, khách xin link lại được. */
@Slf4j
@Component
public class BookingLookupEventProducer {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final String topic;

  public BookingLookupEventProducer(final KafkaTemplate<String, Object> kafkaTemplate,
      @Value("${kafka.topics.booking-lookup-requested}") final String topic) {
    this.kafkaTemplate = kafkaTemplate;
    this.topic = topic;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onBookingLookupRequested(final BookingLookupRequestedEvent event) {
    try {
      this.kafkaTemplate.send(this.topic, event.bookingId().toString(), event).whenComplete((result, ex) -> {
        if (ex != null) {
          log.error("Failed to publish BookingLookupRequestedEvent eventId={} bookingId={}", event.eventId(),
              event.bookingId(), ex);
        }
      });
    } catch (final RuntimeException ex) {
      log.error("Could not send BookingLookupRequestedEvent eventId={} bookingId={}: {}", event.eventId(),
          event.bookingId(), ex.getMessage(), ex);
    }
  }
}
