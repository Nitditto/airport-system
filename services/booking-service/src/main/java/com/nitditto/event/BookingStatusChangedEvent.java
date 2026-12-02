package com.nitditto.event;

import com.nitditto.enums.BookingStatus;
import java.util.UUID;

/** Domain event nội bộ: booking vừa chuyển sang CONFIRMED/CANCELLED/EXPIRED; BookingEventPublisher phát Kafka sau commit. */
public record BookingStatusChangedEvent(UUID bookingId, BookingStatus status) {
}
