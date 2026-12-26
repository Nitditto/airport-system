package com.nitditto.payload.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Integration event: khách xin link xem booking không cần đăng nhập (topic {@code kafka.topics.booking-lookup-requested},
 * key = {@code bookingId}). notification-service gửi link tới email liên hệ của booking. {@code lookupToken} là token
 * thô dùng một lần: không ghi log, không lưu ở bên nhận; booking-service chỉ lưu hash.
 */
public record BookingLookupRequestedEvent(
    UUID eventId,
    Instant occurredAt,
    UUID bookingId,
    String bookingReference,
    String email,
    String lookupToken,
    Instant expiresAt) {

  // LoggingProducerListener của Spring Kafka in payload khi gửi lỗi: không để token lọt vào log.
  @Override
  public String toString() {
    return "BookingLookupRequestedEvent[eventId=" + this.eventId + ", bookingId=" + this.bookingId + ", expiresAt="
        + this.expiresAt + "]";
  }

  public static BookingLookupRequestedEvent of(final Instant now, final UUID bookingId, final String bookingReference,
      final String email, final String lookupToken, final Instant expiresAt) {
    return new BookingLookupRequestedEvent(EventIds.newEventId(), now, bookingId, bookingReference, email,
        lookupToken, expiresAt);
  }
}
