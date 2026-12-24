package com.nitditto.payload.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Admin đã hoàn tay cho khách ở cổng thanh toán: mã giao dịch phía cổng làm bằng chứng đối soát. */
public record MarkRefundSucceededRequest(
    @NotBlank(message = "Provider transaction number is required")
    @Size(max = 64, message = "Provider transaction number must not exceed 64 characters")
    String providerTransactionNo,
    @NotBlank(message = "Reason is required")
    @Size(max = 500, message = "Reason must not exceed 500 characters")
    String reason) {
}
