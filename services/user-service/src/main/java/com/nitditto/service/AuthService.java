package com.nitditto.service;

import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.response.AuthResponse;
import java.util.UUID;

public interface AuthService {

  AuthResponse login(String email, String password);
  AuthResponse signup(UserDTO request);

  AuthResponse refresh(String refreshToken);

  void logout(String refreshToken);

  /** Đổi mật khẩu của chính mình; thu hồi phiên cũ (tokenVersion) và trả phiên mới để người dùng không bị đăng xuất. */
  AuthResponse changePassword(UUID userId, String currentPassword, String newPassword);
}
