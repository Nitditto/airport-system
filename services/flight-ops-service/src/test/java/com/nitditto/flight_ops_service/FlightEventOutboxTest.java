package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.event.FlightEventOutboxRelay;
import com.nitditto.event.FlightEventOutboxWriter;
import com.nitditto.model.FlightEventOutbox;
import com.nitditto.payload.event.FlightInstanceCancelledEvent;
import com.nitditto.payload.event.FlightInstanceCreatedEvent;
import com.nitditto.payload.event.FlightInstanceRescheduledEvent;
import com.nitditto.repository.FlightEventOutboxRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

@ExtendWith(MockitoExtension.class)
class FlightEventOutboxTest {

  @Mock
  private FlightEventOutboxRepository repository;
  @Mock
  private KafkaTemplate<String, Object> kafkaTemplate;
  private final List<FlightEventOutbox> rows = new ArrayList<>();
  private FlightEventOutboxWriter writer;
  private FlightEventOutboxRelay relay;

  @BeforeEach
  void setUp() {
    this.writer = new FlightEventOutboxWriter(this.repository, "created", "cancelled", "rescheduled");
    this.relay = new FlightEventOutboxRelay(this.repository, this.kafkaTemplate);
  }

  private void captureRows() {
    when(this.repository.save(any())).thenAnswer(call -> {
      this.rows.add(call.getArgument(0));
      return call.getArgument(0);
    });
  }

  @Test
  void eventsAreStoredAndSentUnchangedInOrderThenRemoved() {
    this.captureRows();
    final var created = FlightInstanceCreatedEvent.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    final var rescheduled = FlightInstanceRescheduledEvent.of(UUID.randomUUID(), UUID.randomUUID(),
        LocalDateTime.of(2027, 2, 1, 8, 0), LocalDateTime.of(2027, 2, 1, 9, 30));
    final var cancelled = FlightInstanceCancelledEvent.of(UUID.randomUUID(), UUID.randomUUID());
    this.writer.onFlightInstanceCreated(created);
    this.writer.onFlightInstanceRescheduled(rescheduled);
    this.writer.onFlightInstanceCancelled(cancelled);
    when(this.repository.findNextBatch(any())).thenReturn(this.rows);
    when(this.kafkaTemplate.send(any(String.class), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

    this.relay.publishPending();

    final var topics = ArgumentCaptor.forClass(String.class);
    final var keys = ArgumentCaptor.forClass(String.class);
    final var events = ArgumentCaptor.forClass(Object.class);
    verify(this.kafkaTemplate, org.mockito.Mockito.times(3)).send(topics.capture(), keys.capture(), events.capture());
    assertThat(topics.getAllValues()).containsExactly("created", "rescheduled", "cancelled");
    assertThat(keys.getAllValues().get(0)).isEqualTo(created.flightInstanceId().toString());
    assertThat(events.getAllValues()).containsExactly(created, rescheduled, cancelled);
    verify(this.repository).delete(this.rows.get(2));
  }

  @Test
  void failedSendKeepsTheRowAndStopsTheBatch() {
    this.captureRows();
    this.writer.onFlightInstanceCancelled(FlightInstanceCancelledEvent.of(UUID.randomUUID(), UUID.randomUUID()));
    this.writer.onFlightInstanceCancelled(FlightInstanceCancelledEvent.of(UUID.randomUUID(), UUID.randomUUID()));
    when(this.repository.findNextBatch(any())).thenReturn(this.rows);
    when(this.kafkaTemplate.send(eq("cancelled"), any(), any()))
        .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")));

    this.relay.publishPending();

    verify(this.repository, never()).delete(any());
    verify(this.kafkaTemplate).send(eq("cancelled"), any(), any());
    assertThat(this.rows.get(0).getAttempts()).isEqualTo(1);
    assertThat(this.rows.get(0).getLastError()).contains("broker down");
    assertThat(this.rows.get(1).getAttempts()).isZero();
  }
}
