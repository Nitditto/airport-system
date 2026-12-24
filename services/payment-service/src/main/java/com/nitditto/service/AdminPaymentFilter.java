package com.nitditto.service;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import java.time.Instant;
import java.util.UUID;

public record AdminPaymentFilter(PaymentStatus status, PaymentGateway provider, UUID bookingId, Instant from,
    Instant to) {
}
