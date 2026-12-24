package com.nitditto.service;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code refunded}: true = đã có lệnh hoàn ({@code refundId}), false = chưa. Cần vì payment DUPLICATE giữ
 * nguyên trạng thái sau khi hoàn.
 */
public record AdminPaymentFilter(PaymentStatus status, PaymentGateway provider, UUID bookingId, Instant from,
    Instant to, Boolean refunded) {
}
