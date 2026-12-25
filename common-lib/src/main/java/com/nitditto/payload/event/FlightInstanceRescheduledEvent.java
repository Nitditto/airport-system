package com.nitditto.payload.event;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Integration event: hãng đổi giờ khởi hành của một flight instance (topic {@code kafka.topics.flight-instance-rescheduled},
 * key = {@code flightInstanceId}). booking-service nghe để gửi email giờ mới cho khách đã xác nhận. Giờ là giờ địa phương
 * của sân bay đi, như {@code FlightInstance.departureDateTime}.
 */
public record FlightInstanceRescheduledEvent(
    UUID eventId,
    Instant occurredAt,
    UUID flightInstanceId,
    UUID flightId,
    LocalDateTime previousDepartureDateTime,
    LocalDateTime departureDateTime) {

  public static FlightInstanceRescheduledEvent of(final UUID flightInstanceId, final UUID flightId,
      final LocalDateTime previousDepartureDateTime, final LocalDateTime departureDateTime) {
    return new FlightInstanceRescheduledEvent(EventIds.newEventId(), Instant.now(), flightInstanceId, flightId,
        previousDepartureDateTime, departureDateTime);
  }
}
