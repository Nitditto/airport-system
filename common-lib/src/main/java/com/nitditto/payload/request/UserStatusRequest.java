package com.nitditto.payload.request;

import com.nitditto.enums.UserStatus;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserStatusRequest {

  @NotNull(message = "Status is required")
  private UserStatus status;
}
