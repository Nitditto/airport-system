package com.nitditto.controller;

import com.nitditto.service.LoginAttemptLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.RequestHeader;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.ForgotPasswordRequest;
import com.nitditto.payload.request.LoginRequest;
import com.nitditto.payload.request.RefreshTokenRequest;
import com.nitditto.payload.request.ResetPasswordRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.AuthResponse;
import com.nitditto.service.AuthService;
import com.nitditto.service.PasswordResetService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

  private final AuthService authService;
  private final PasswordResetService passwordResetService;
  private final LoginAttemptLimiter loginAttemptLimiter;

  @PostMapping("/signup")
  public ResponseEntity<ApiResponse<AuthResponse>> signup(@RequestBody @Valid final UserDTO userDTO) {
    return ResponseEntity.ok(ApiResponse.success(this.authService.signup(userDTO)));
  }

  @PostMapping("/login")
  public ResponseEntity<ApiResponse<AuthResponse>> login(@RequestBody @Valid final LoginRequest request,
      @RequestHeader(value = "X-Forwarded-For", required = false) final String forwardedFor,
      final HttpServletRequest servletRequest) {
    // Gateway ghi X-Forwarded-For và bỏ giá trị client tự gửi.
    final String clientIp = forwardedFor != null ? forwardedFor.split(",")[0].trim() : servletRequest.getRemoteAddr();
    this.loginAttemptLimiter.acquire(request.getEmail(), clientIp);
    final AuthResponse response = this.authService.login(request.getEmail(), request.getPassword());
    this.loginAttemptLimiter.reset(request.getEmail(), clientIp);
    return ResponseEntity.ok(ApiResponse.success(response));
  }

  @PostMapping("/refresh")
  public ResponseEntity<ApiResponse<AuthResponse>> refresh(@RequestBody @Valid final RefreshTokenRequest request) {
    return ResponseEntity.ok(ApiResponse.success(this.authService.refresh(request.getRefreshToken())));
  }

  // Luôn 200 cùng một câu: không để lộ email nào có tài khoản.
  @PostMapping("/password/forgot")
  public ResponseEntity<ApiResponse<Void>> forgotPassword(@RequestBody @Valid final ForgotPasswordRequest request) {
    this.passwordResetService.requestReset(request.email());
    return ResponseEntity.ok(ApiResponse.success(null));
  }

  @PostMapping("/password/reset")
  public ResponseEntity<ApiResponse<Void>> resetPassword(@RequestBody @Valid final ResetPasswordRequest request) {
    this.passwordResetService.resetPassword(request.token(), request.newPassword());
    return ResponseEntity.ok(ApiResponse.success(null));
  }

  @PostMapping("/logout")
  public ResponseEntity<Void> logout(@RequestBody @Valid final RefreshTokenRequest request) {
    this.authService.logout(request.getRefreshToken());
    return ResponseEntity.noContent().build();
  }

}
