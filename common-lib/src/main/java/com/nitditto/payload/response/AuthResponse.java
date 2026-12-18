package com.nitditto.payload.response;

import com.nitditto.payload.dto.UserDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AuthResponse {

  private String jwt;
  // Dùng một lần: POST /auth/refresh trả cặp token mới và vô hiệu token này.
  private String refreshToken;
  private String message;
  private String title;
  private UserDTO user;
}
