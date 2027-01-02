package com.nitditto.payload.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

// requestId do client sinh, gửi lại cùng id thì không cộng tiền lần nữa.
public record WalletTopUpRequest(
    @NotNull(message = "Request id is required") UUID requestId,
    @NotNull(message = "Amount is required") @Min(value = 10000, message = "Amount must be at least 10000")
    @Max(value = 20000000, message = "Amount must not exceed 20000000") Double amount) {
}
