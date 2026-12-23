package com.nitditto.payload.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChangePasswordRequest {

  @NotBlank(message = "Current password is required")
  private String currentPassword;

  // Tối đa 72: BCrypt chỉ đọc 72 byte đầu, dài hơn là bị cắt âm thầm.
  @NotBlank(message = "New password is required")
  @Size(min = 8, max = 72, message = "New password must be 8 to 72 characters")
  private String newPassword;
}
