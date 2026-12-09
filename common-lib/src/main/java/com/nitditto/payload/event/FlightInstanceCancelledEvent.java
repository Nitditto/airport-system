package com.nitditto.payload.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Integration event: hãng huỷ một flight instance (topic {@code kafka.topics.flight-instance-cancelled},
 * key = {@code flightInstanceId}). booking-service nghe để huỷ các booking của chuyến và hoàn tiền đầy đủ.
 */
public record FlightInstanceCancelledEvent(
    UUID eventId,
    Instant occurredAt,
    UUID flightInstanceId,
    UUID flightId) {

  public static FlightInstanceCancelledEvent of(final UUID flightInstanceId, final UUID flightId) {
    return new FlightInstanceCancelledEvent(EventIds.newEventId(), Instant.now(), flightInstanceId, flightId);
  }
}
