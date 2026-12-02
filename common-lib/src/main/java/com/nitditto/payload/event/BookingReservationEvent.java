package com.nitditto.payload.event;

import com.nitditto.enums.BookingStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Integration event: booking đổi trạng thái (topic {@code kafka.topics.booking-reservation-confirmed|cancelled|expired},
 * key = {@code bookingId}). Mang sẵn email liên hệ và dữ liệu hiển thị để notification-service gửi email mà không phải
 * gọi ngược service khác. {@code flightNumber}/{@code totalAmount}... có thể null nếu service nguồn không trả được.
 */
public record BookingReservationEvent(
    UUID eventId,
    Instant occurredAt,
    UUID bookingId,
    String bookingReference,
    BookingStatus status,
    String contactEmail,
    String flightNumber,
    String originCode,
    String destinationCode,
    LocalDateTime departureTime,
    Double totalAmount,
    List<String> passengerNames) {

  @SuppressWarnings("checkstyle:ParameterNumber")
  public static BookingReservationEvent of(final UUID bookingId, final String bookingReference,
      final BookingStatus status, final String contactEmail, final String flightNumber, final String originCode,
      final String destinationCode, final LocalDateTime departureTime, final Double totalAmount,
      final List<String> passengerNames) {
    return new BookingReservationEvent(EventIds.newEventId(), Instant.now(), bookingId, bookingReference, status,
        contactEmail, flightNumber, originCode, destinationCode, departureTime, totalAmount, passengerNames);
  }
}
