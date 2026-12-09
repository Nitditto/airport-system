package com.nitditto.service;

import com.nitditto.model.User;

public interface RefreshTokenService {

  /** Phát refresh token mới cho user; trả giá trị thô (chỉ lộ đúng một lần). */
  String issue(User user);

  /**
   * Đổi token cũ lấy user: token bị thu hồi mà vẫn được đem ra dùng (nghi bị đánh cắp) thì thu hồi mọi token của user.
   * Ném BadCredentialsException cho mọi token không dùng được.
   */
  User consume(String rawToken);

  /** Đăng xuất: thu hồi đúng token này; token lạ/đã thu hồi thì bỏ qua. */
  void revoke(String rawToken);
}
