package com.nitditto.payload.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Chủ hãng tạo tài khoản nhân viên; hãng lấy từ người gọi, mật khẩu tạm do server sinh. */
public record CreateStaffRequest(
    @NotBlank(message = "Full name is required")
    @Size(max = 120, message = "Full name must be at most 120 characters")
    String fullName,
    @NotBlank(message = "Email is required")
    @Email(message = "Email is invalid")
    String email,
    @Size(max = 20, message = "Phone must be at most 20 characters")
    String phone) {
}
