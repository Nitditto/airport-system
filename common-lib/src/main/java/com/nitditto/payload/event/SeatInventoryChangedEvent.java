package com.nitditto.payload.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Integration event: số ghế đã bán của một flight instance đổi (topic {@code kafka.topics.seat-inventory-changed},
 * key = {@code flightInstanceId}). Mang giá trị tuyệt đối (tổng ghế đã bán trên mọi cabin) để consumer đặt lại
 * thay vì cộng dồn: nhận trùng hay lệch thứ tự nhẹ vẫn hội tụ về đúng số.
 */
public record SeatInventoryChangedEvent(
    UUID eventId,
    Instant occurredAt,
    UUID flightInstanceId,
    int bookedSeats) {

  public static SeatInventoryChangedEvent of(final UUID flightInstanceId, final int bookedSeats) {
    return new SeatInventoryChangedEvent(EventIds.newEventId(), Instant.now(), flightInstanceId, bookedSeats);
  }
}
