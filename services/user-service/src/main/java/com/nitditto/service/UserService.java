package com.nitditto.service;

import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.CreateUserRequest;
import com.nitditto.payload.request.UpdateProfileRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserService {

  UserDTO getUserByEmail(String email);

  /**
   * Trả thông tin user theo id. Chỉ chính chủ (email trong JWT trùng email của user) hoặc SYSTEM_ADMIN được đọc;
   * người khác nhận AccessDeniedException (403) — chặn IDOR đọc thông tin user khác qua id.
   */
  UserDTO getUserById(UUID id, String requesterEmail, boolean requesterIsAdmin);

  Page<UserDTO> searchUsers(String q, UserRole role, UserStatus status, Pageable pageable);

  Map<UUID, UserDTO> getUsersByIds(List<UUID> ids);

  /** Version mà token còn hiệu lực phải mang (gateway hỏi). */
  int getTokenVersion(UUID id);

  /** Tạo tài khoản owner/admin (ADMIN). Mật khẩu tạm do server sinh, trả đúng một lần. Khách tự đăng ký, không qua đây. */
  CreatedUserResponse createUser(UUID actorId, CreateUserRequest request);

  /** Cấp lại mật khẩu tạm cho người khác (ADMIN): thu hồi phiên cũ, buộc đổi mật khẩu lần đầu, trả mật khẩu một lần. */
  CreatedUserResponse resetPassword(UUID actorId, UUID targetId);

  /** Đổi vai trò (ADMIN). Tăng tokenVersion để mọi refresh token cũ mất hiệu lực; admin không tự đổi role của mình. */
  UserDTO updateUserRole(UUID actorId, UUID targetId, UserRole role);

  /** Khoá/mở khoá tài khoản (ADMIN). Khoá tăng tokenVersion; admin không tự khoá chính mình. */
  UserDTO updateUserStatus(UUID actorId, UUID targetId, UserStatus status);

  /** Chính chủ sửa tên và số điện thoại; SĐT rỗng được lưu là null. */
  UserDTO updateProfile(UUID userId, UpdateProfileRequest request);
}
