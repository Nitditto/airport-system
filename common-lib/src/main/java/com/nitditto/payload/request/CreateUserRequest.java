package com.nitditto.payload.request;

import com.nitditto.enums.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Admin tạo tài khoản owner/admin. Không có mật khẩu: server tự sinh để admin không phải đặt mật khẩu hộ. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateUserRequest {

  @NotBlank(message = "Full name is required")
  @Size(max = 120, message = "Full name must be at most 120 characters")
  private String fullName;

  @NotBlank(message = "Email is required")
  @Email(message = "Email is invalid")
  private String email;

  @Size(max = 20, message = "Phone must be at most 20 characters")
  private String phone;

  @NotNull(message = "Role is required")
  private UserRole role;
}
