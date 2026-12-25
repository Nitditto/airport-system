package com.nitditto.controller;

import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.ChangePasswordRequest;
import com.nitditto.payload.request.CreateUserRequest;
import com.nitditto.payload.request.UpdateProfileRequest;
import com.nitditto.payload.response.AuthResponse;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.payload.request.UserRoleRequest;
import com.nitditto.payload.request.UserStatusRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.AuthService;
import com.nitditto.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/users")
public class UserController {

  private final UserService userService;
  private final AuthService authService;

  @GetMapping("/profile")
  public ResponseEntity<ApiResponse<UserDTO>> getUserProfile() {
    final String email = SecurityContextHolder.getContext().getAuthentication().getName();
    return ResponseEntity.ok(ApiResponse.success(this.userService.getUserByEmail(email)));
  }

  @GetMapping("/{id}")
  public ResponseEntity<ApiResponse<UserDTO>> getUserById(@PathVariable("id") final UUID id) {
    final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    final boolean isAdmin = authentication.getAuthorities().stream()
        .anyMatch(authority -> UserRole.ROLE_SYSTEM_ADMIN.name().equals(authority.getAuthority()));
    return ResponseEntity.ok(ApiResponse.success(
        this.userService.getUserById(id, authentication.getName(), isAdmin)));
  }

  @PatchMapping("/{id}/status")
  public ResponseEntity<ApiResponse<UserDTO>> updateStatus(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId, @RequestBody @Valid final UserStatusRequest request) {
    return ResponseEntity.ok(ApiResponse.success(
        this.userService.updateUserStatus(actorId, id, request.getStatus())));
  }

  @PatchMapping("/{id}/role")
  public ResponseEntity<ApiResponse<UserDTO>> updateRole(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId, @RequestBody @Valid final UserRoleRequest request) {
    return ResponseEntity.ok(ApiResponse.success(
        this.userService.updateUserRole(actorId, id, request.getRole())));
  }

  @PostMapping
  public ResponseEntity<ApiResponse<CreatedUserResponse>> createUser(
      @RequestHeader("X-User-Id") final UUID actorId, @RequestBody @Valid final CreateUserRequest request) {
    // no-store: response chứa mật khẩu tạm, không để proxy/trình duyệt cache lại.
    return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(this.userService.createUser(actorId, request)));
  }

  @PostMapping("/{id}/password-reset")
  public ResponseEntity<ApiResponse<CreatedUserResponse>> resetPassword(@PathVariable("id") final UUID id,
      @RequestHeader("X-User-Id") final UUID actorId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(this.userService.resetPassword(actorId, id)));
  }

  @PutMapping("/me")
  public ResponseEntity<ApiResponse<UserDTO>> updateProfile(@RequestHeader("X-User-Id") final UUID userId,
      @RequestBody @Valid final UpdateProfileRequest request) {
    return ResponseEntity.ok(ApiResponse.success(this.userService.updateProfile(userId, request)));
  }

  @PostMapping("/me/password")
  public ResponseEntity<ApiResponse<AuthResponse>> changePassword(@RequestHeader("X-User-Id") final UUID userId,
      @RequestBody @Valid final ChangePasswordRequest request) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(
        this.authService.changePassword(userId, request.getCurrentPassword(), request.getNewPassword())));
  }

  @GetMapping
  public ResponseEntity<ApiResponse<Page<UserDTO>>> searchUsers(
      @RequestParam(required = false) final String q,
      @RequestParam(required = false) final UserRole role,
      @RequestParam(required = false) final UserStatus status, final Pageable pageable) {
    return ResponseEntity.ok(ApiResponse.success(this.userService.searchUsers(q, role, status, pageable)));
  }

  @PostMapping("/batch-by-ids")
  public ResponseEntity<ApiResponse<Map<UUID, UserDTO>>> getUsersByIds(
      @RequestBody @Size(max = 200, message = "At most 200 ids per batch request") final List<UUID> ids) {
    return ResponseEntity.ok(ApiResponse.success(this.userService.getUsersByIds(ids)));
  }
}
