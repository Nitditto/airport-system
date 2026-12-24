package com.nitditto.payload.request;

import com.nitditto.enums.AdminRefundMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AdminCancelBookingRequest(
    @NotNull(message = "Refund mode is required") AdminRefundMode refundMode,
    @NotBlank(message = "Reason is required")
    @Size(max = 500, message = "Reason must not exceed 500 characters")
    String reason) {
}
