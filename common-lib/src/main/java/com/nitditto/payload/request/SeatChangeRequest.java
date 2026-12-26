package com.nitditto.payload.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** Khách đổi một ghế của booking sang ghế khác cùng chuyến, cùng hạng. */
public record SeatChangeRequest(
    @NotNull(message = "Current seat is required") UUID fromSeatInstanceId,
    @NotNull(message = "New seat is required") UUID toSeatInstanceId) {
}
