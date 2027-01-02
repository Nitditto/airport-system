package com.nitditto.payload.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

// Số tiền có dấu: dương là cộng, âm là trừ.
public record WalletAdjustRequest(
    @NotNull(message = "Request id is required") UUID requestId,
    @NotNull(message = "Amount is required") @Min(value = -100000000, message = "Amount is too large")
    @Max(value = 100000000, message = "Amount is too large") Double amount,
    @NotBlank(message = "Reason is required") @Size(max = 100, message = "Reason must not exceed 100 characters")
    String reason) {
}
