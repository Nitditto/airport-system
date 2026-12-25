package com.nitditto.payload.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
    @NotBlank(message = "Reset token is required") @Size(max = 100) String token,
    // Tối đa 72: BCrypt chỉ đọc 72 byte đầu, dài hơn là bị cắt âm thầm.
    @NotBlank(message = "New password is required")
    @Size(min = 8, max = 72, message = "New password must be 8 to 72 characters") String newPassword) {
}
