package com.nitditto.payload.request;

import com.nitditto.enums.PaymentGateway;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Khách đổi một ghế của booking sang ghế khác cùng chuyến, cùng hạng. {@code paymentGateway} chỉ cần khi ghế mới đắt
 * hơn (khách trả phần chênh).
 */
public record SeatChangeRequest(
    @NotNull(message = "Current seat is required") UUID fromSeatInstanceId,
    @NotNull(message = "New seat is required") UUID toSeatInstanceId,
    PaymentGateway paymentGateway) {
}
