package com.nitditto.service;

public interface PasswordResetService {

  /** Không báo email có tồn tại hay không, cũng không báo khi bị giới hạn: kết quả luôn như nhau với người gọi. */
  void requestReset(String email);

  /** Đặt mật khẩu mới bằng link một lần; thành công thì mọi phiên đăng nhập cũ hết hiệu lực. */
  void resetPassword(String token, String newPassword);
}
