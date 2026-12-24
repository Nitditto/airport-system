package com.nitditto.payload.response;

import com.nitditto.enums.BookingStatus;
import com.nitditto.model.BookingOutboxEvent;
import java.time.Instant;
import java.util.UUID;

public record OutboxEventResponse(UUID id, UUID eventId, UUID bookingId, BookingStatus bookingStatus,
    BookingOutboxEvent.Status status, int attempts, String lastError, Instant createdAt, Instant publishedAt) {

  public static OutboxEventResponse of(final BookingOutboxEvent row) {
    return new OutboxEventResponse(row.getId(), row.getEventId(), row.getBookingId(), row.getBookingStatus(),
        row.getStatus(), row.getAttempts(), row.getLastError(), row.getCreatedAt(), row.getPublishedAt());
  }
}
