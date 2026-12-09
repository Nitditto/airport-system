package com.nitditto.controller;

import com.nitditto.enums.UserRole;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.UserStatusRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.service.UserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/users")
public class UserController {

  private final UserService userService;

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

  @GetMapping
  public ResponseEntity<ApiResponse<List<UserDTO>>> getAllUsers() {
    return ResponseEntity.ok(ApiResponse.success(this.userService.getAllUsers()));
  }
}
