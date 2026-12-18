package com.nitditto.payload.request;

import com.nitditto.enums.UserRole;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserRoleRequest {

  @NotNull(message = "Role is required")
  private UserRole role;
}
