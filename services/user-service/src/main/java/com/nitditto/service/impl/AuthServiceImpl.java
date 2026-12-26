package com.nitditto.service.impl;

import com.nitditto.Mapper.UserMapper;
import com.nitditto.config.JwtProvider;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.response.AuthResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.AuthService;
import com.nitditto.service.CustomUserDetailsService;
import com.nitditto.service.RefreshTokenService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthServiceImpl implements AuthService {

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtProvider jwtProvider;
  private final CustomUserDetailsService customUserDetailsService;
  private final RefreshTokenService refreshTokenService;

  private static final String INVALID_CREDENTIALS = "Invalid email or password";
  // Hash giả để email không tồn tại vẫn tốn một lần BCrypt như email có thật (tạo lười, một lần).
  private volatile String dummyHash;
  /*
   * 1. Check if email already exists
   * 2. Encode password using BCrypt
   * 3. Save user in database
   * 4. Generate JWT token
   * 5. Return token and user information
   */

  @Override
  @Transactional
  public AuthResponse signup(final UserDTO request) {
    final User existingUser = this.userRepository.findByEmail(request.getEmail());
    if (existingUser != null) {
      throw new BusinessException("Email already registered");
    }
    // Đăng ký công khai chỉ tạo tài khoản khách hàng. Role khác (owner/admin) trong body là leo thang quyền:
    // từ chối hẳn thay vì âm thầm hạ xuống ROLE_USER để hành vi đó lộ ra.
    if (request.getRole() != null && request.getRole() != UserRole.ROLE_USER) {
      throw new BusinessException("Public sign-up can only create customer accounts");
    }
    final User newUser = User.builder()
        .email(request.getEmail())
        .password(this.passwordEncoder.encode(request.getPassword()))
        .phone(request.getPhone())
        .role(UserRole.ROLE_USER)
        .fullName(request.getFullName())
        .lastLogin(LocalDateTime.now())
        .build();

    final User savedUser = this.userRepository.save(newUser);

    final GrantedAuthority authority = new SimpleGrantedAuthority(savedUser.getRole().toString());
    final Authentication authentication = new UsernamePasswordAuthenticationToken(
        savedUser.getEmail(), savedUser.getPassword(), List.of(authority));

    final String jwt = this.jwtProvider.generateToken(
        authentication, savedUser.getId(), savedUser.getTokenVersion(), savedUser.getAirlineId());

    final AuthResponse authResponse = new AuthResponse();
    authResponse.setJwt(jwt);
    authResponse.setRefreshToken(this.refreshTokenService.issue(savedUser));
    authResponse.setUser(UserMapper.toDTO(savedUser));
    authResponse.setTitle("Welcome " + savedUser.getFullName());
    authResponse.setMessage("Registered Successfully");

    return authResponse;
  }

  /*
   * 1. Load user by email
   * 2. Compare password with BCrypt
   * 3. Update "lastLogin" time
   * 4. Generate Jwt token
   * 5. Return token and user information
   */
  @Override
  @Transactional
  public AuthResponse login(final String email, final String password) {
    final Authentication authentication = this.authenticate(email, password);

    final User user = this.userRepository.findByEmail(email);
    // Sau khi mật khẩu đúng mới báo khoá: sai mật khẩu vẫn nhận lỗi chung, không lộ tài khoản có tồn tại/bị khoá.
    if (user.getStatus() == UserStatus.LOCKED) {
      throw new ForbiddenException("Account is locked");
    }
    user.setLastLogin(LocalDateTime.now());
    this.userRepository.save(user);

    final String jwt = this.jwtProvider.generateToken(authentication, user.getId(), user.getTokenVersion(), user.getAirlineId());
    final AuthResponse authResponse = new AuthResponse();
    authResponse.setJwt(jwt);
    authResponse.setRefreshToken(this.refreshTokenService.issue(user));
    authResponse.setUser(UserMapper.toDTO(user));
    authResponse.setTitle("Welcome back " + user.getFullName());
    authResponse.setMessage("Login Successfully");
    return authResponse;

  }

  // NOT_SUPPORTED: consume() và issue() tự mở transaction riêng, nên việc thu hồi khi token bị dùng lại vẫn commit.
  @Override
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public AuthResponse refresh(final String refreshToken) {
    final User user = this.refreshTokenService.consume(refreshToken);
    final Authentication authentication = new UsernamePasswordAuthenticationToken(
        user.getEmail(), null, List.of(new SimpleGrantedAuthority(user.getRole().toString())));
    final AuthResponse authResponse = new AuthResponse();
    authResponse.setJwt(this.jwtProvider.generateToken(authentication, user.getId(), user.getTokenVersion(), user.getAirlineId()));
    authResponse.setRefreshToken(this.refreshTokenService.issue(user));
    authResponse.setUser(UserMapper.toDTO(user));
    authResponse.setMessage("Token refreshed");
    return authResponse;
  }

  @Override
  @Transactional
  public void logout(final String refreshToken) {
    this.refreshTokenService.revoke(refreshToken);
  }

  // Email không tồn tại và sai mật khẩu trả CÙNG một lỗi (401), và cả hai đều chạy BCrypt: khác mã lỗi hay khác thời
  // gian phản hồi đều cho kẻ tấn công dò ra email nào đã đăng ký.
  private Authentication authenticate(final String email, final String password) {
    final UserDetails userDetails;
    try {
      userDetails = this.customUserDetailsService.loadUserByUsername(email);
    } catch (final UsernameNotFoundException ex) {
      this.passwordEncoder.matches(password, this.dummyHash());
      throw new BadCredentialsException(INVALID_CREDENTIALS);
    }
    if (!this.passwordEncoder.matches(password, userDetails.getPassword())) {
      throw new BadCredentialsException(INVALID_CREDENTIALS);
    }
    return new UsernamePasswordAuthenticationToken(
        userDetails, null, userDetails.getAuthorities());
  }

  private String dummyHash() {
    String hash = this.dummyHash;
    if (hash == null) {
      hash = this.passwordEncoder.encode(UUID.randomUUID().toString());
      this.dummyHash = hash;
    }
    return hash;
  }

  @Override
  @Transactional
  public AuthResponse changePassword(final UUID userId, final String currentPassword, final String newPassword) {
    final User user = this.userRepository.findById(userId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
    if (!this.passwordEncoder.matches(currentPassword, user.getPassword())) {
      throw new BusinessException("Current password is incorrect");
    }
    if (currentPassword.equals(newPassword)) {
      throw new BusinessException("New password must be different from the current password");
    }
    user.setPassword(this.passwordEncoder.encode(newPassword));
    user.setMustChangePassword(false);
    user.setTokenVersion(user.getTokenVersion() + 1);
    this.userRepository.save(user);
    log.info("Password changed: userId={}", userId);

    final Authentication authentication = new UsernamePasswordAuthenticationToken(
        user.getEmail(), null, List.of(new SimpleGrantedAuthority(user.getRole().toString())));
    final AuthResponse response = new AuthResponse();
    response.setJwt(this.jwtProvider.generateToken(authentication, user.getId(), user.getTokenVersion(), user.getAirlineId()));
    response.setRefreshToken(this.refreshTokenService.issue(user));
    response.setUser(UserMapper.toDTO(user));
    response.setMessage("Password changed");
    return response;
  }
}
