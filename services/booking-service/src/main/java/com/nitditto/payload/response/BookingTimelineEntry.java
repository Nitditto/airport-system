package com.nitditto.payload.response;

import com.nitditto.enums.RefundStatus;
import com.nitditto.model.BookingOutboxEvent;
import java.time.Instant;

/**
 * Một mốc của booking. {@code emailStatus}/{@code emailSentAt} chỉ có ở mốc sinh email (dòng outbox);
 * {@code refundAmount}/{@code refundStatus} chỉ có ở mốc CANCELLED.
 */
public record BookingTimelineEntry(Instant at, Type type, Double refundAmount, RefundStatus refundStatus,
    BookingOutboxEvent.Status emailStatus, Instant emailSentAt) {

  public enum Type { CREATED, CONFIRMED, TICKETS_ISSUED, TICKET_EMAIL_RESENT, CANCELLED, EXPIRED, FLIGHT_RESCHEDULED,
    PAYMENT_FAILED, REFUNDED }

  public static BookingTimelineEntry of(final Instant at, final Type type) {
    return new BookingTimelineEntry(at, type, null, null, null, null);
  }
}
