package com.nitditto.payload.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Người dùng tự sửa hồ sơ. Email và vai trò không sửa ở đây. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProfileRequest {

  @NotBlank(message = "Full name is required")
  @Size(max = 120, message = "Full name must be at most 120 characters")
  private String fullName;

  @Size(max = 20, message = "Phone must be at most 20 characters")
  private String phone;
}
