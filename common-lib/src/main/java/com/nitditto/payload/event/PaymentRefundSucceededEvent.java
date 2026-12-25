package com.nitditto.payload.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Integration event: một khoản hoàn tiền chuyển sang SUCCESS (tự động qua cổng hoặc admin đánh dấu hoàn tay); topic
 * {@code kafka.topics.payment-refund-succeeded}, key = {@code bookingId}. booking-service nghe để báo khách tiền đã về.
 */
public record PaymentRefundSucceededEvent(
    UUID eventId,
    Instant occurredAt,
    UUID refundId,
    UUID paymentId,
    UUID bookingId,
    Double amount) {

  public static PaymentRefundSucceededEvent of(final UUID refundId, final UUID paymentId, final UUID bookingId,
      final Double amount) {
    return new PaymentRefundSucceededEvent(EventIds.newEventId(), Instant.now(), refundId, paymentId, bookingId, amount);
  }
}
