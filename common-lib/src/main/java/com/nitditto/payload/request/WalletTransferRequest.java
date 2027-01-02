package com.nitditto.payload.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record WalletTransferRequest(
    @NotNull(message = "Request id is required") UUID requestId,
    @NotBlank(message = "Recipient code is required") String toCode,
    @NotNull(message = "Amount is required") @Min(value = 10000, message = "Amount must be at least 10000")
    @Max(value = 20000000, message = "Amount must not exceed 20000000") Double amount,
    @Size(max = 100, message = "Note must not exceed 100 characters") String note) {
}
