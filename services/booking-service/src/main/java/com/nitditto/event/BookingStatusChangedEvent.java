package com.nitditto.event;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import java.util.UUID;

/**
 * Domain event nội bộ: booking vừa chuyển sang CONFIRMED/CANCELLED/EXPIRED; BookingOutboxWriter ghi outbox trong cùng
 * transaction.
 * {@code refundAmount}/{@code refundStatus} chỉ có khi huỷ (kết quả hoàn tiền, xem {@code BookingRefundService.Outcome}).
 */
public record BookingStatusChangedEvent(UUID bookingId, BookingStatus status, Double refundAmount,
    RefundStatus refundStatus) {

  public BookingStatusChangedEvent(final UUID bookingId, final BookingStatus status) {
    this(bookingId, status, null, null);
  }
}
