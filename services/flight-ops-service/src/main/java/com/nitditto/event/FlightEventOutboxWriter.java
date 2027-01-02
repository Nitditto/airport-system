package com.nitditto.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nitditto.model.FlightEventOutbox;
import com.nitditto.payload.event.FlightInstanceCancelledEvent;
import com.nitditto.payload.event.FlightInstanceCreatedEvent;
import com.nitditto.payload.event.FlightInstanceRescheduledEvent;
import com.nitditto.repository.FlightEventOutboxRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.support.JacksonUtils;
import org.springframework.stereotype.Component;

/**
 * Ghi event chuyến bay vào outbox ngay trong transaction của người phát: chuyến và event cùng commit hoặc cùng
 * rollback, Kafka chết cũng không mất event. {@link FlightEventOutboxRelay} gửi đi.
 */
@Component
public class FlightEventOutboxWriter {

  static final ObjectMapper JSON = JacksonUtils.enhancedObjectMapper();

  private final FlightEventOutboxRepository repository;
  private final String createdTopic;
  private final String cancelledTopic;
  private final String rescheduledTopic;

  public FlightEventOutboxWriter(final FlightEventOutboxRepository repository,
      @Value("${kafka.topics.flight-instance-created}") final String createdTopic,
      @Value("${kafka.topics.flight-instance-cancelled}") final String cancelledTopic,
      @Value("${kafka.topics.flight-instance-rescheduled}") final String rescheduledTopic) {
    this.repository = repository;
    this.createdTopic = createdTopic;
    this.cancelledTopic = cancelledTopic;
    this.rescheduledTopic = rescheduledTopic;
  }

  @EventListener
  public void onFlightInstanceCreated(final FlightInstanceCreatedEvent event) {
    this.store(this.createdTopic, event.flightInstanceId(), event);
  }

  @EventListener
  public void onFlightInstanceCancelled(final FlightInstanceCancelledEvent event) {
    this.store(this.cancelledTopic, event.flightInstanceId(), event);
  }

  @EventListener
  public void onFlightInstanceRescheduled(final FlightInstanceRescheduledEvent event) {
    this.store(this.rescheduledTopic, event.flightInstanceId(), event);
  }

  private void store(final String topic, final UUID flightInstanceId, final Object event) {
    final FlightEventOutbox row = new FlightEventOutbox();
    row.setTopic(topic);
    row.setEventKey(String.valueOf(flightInstanceId));
    row.setEventType(event.getClass().getName());
    try {
      row.setPayload(JSON.writeValueAsString(event));
    } catch (final JsonProcessingException ex) {
      throw new IllegalStateException("Cannot serialize " + event.getClass().getSimpleName(), ex);
    }
    this.repository.save(row);
  }
}
