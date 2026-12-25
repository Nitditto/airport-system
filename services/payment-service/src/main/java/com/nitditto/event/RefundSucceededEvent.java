package com.nitditto.event;

import java.util.UUID;

/** Domain event nội bộ (Spring event) khi một refund chuyển sang SUCCESS; gửi Kafka sau commit. */
public record RefundSucceededEvent(UUID refundId, UUID paymentId, UUID bookingId, Double amount) {
}
