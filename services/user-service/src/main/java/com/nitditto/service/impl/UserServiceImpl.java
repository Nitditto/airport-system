package com.nitditto.service.impl;

import com.nitditto.Mapper.UserMapper;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.request.CreateUserRequest;
import com.nitditto.payload.request.UpdateProfileRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.repository.spec.UserSpecs;
import com.nitditto.service.UserService;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

  // Bỏ ký tự dễ nhầm (0/O, 1/l/I) vì mật khẩu tạm được đọc/gõ lại bằng tay.
  private static final String PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789@#$%&*";
  private static final int PASSWORD_LENGTH = 16;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Override
  public UserDTO getUserByEmail(final String email) {
    final User user = this.userRepository.findByEmail(email);
    if (user == null) {
      throw new ResourceNotFoundException("User", "email", email);
    }
    return UserMapper.toDTO(user);
  }

  @Override
  public UserDTO getUserById(final UUID id, final String requesterEmail, final boolean requesterIsAdmin) {
    final User user = this.userRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", id));
    if (!requesterIsAdmin && (requesterEmail == null || !requesterEmail.equalsIgnoreCase(user.getEmail()))) {
      throw new AccessDeniedException("Not allowed to read another user's profile");
    }
    return UserMapper.toDTO(user);
  }

  @Override
  public Page<UserDTO> searchUsers(final String q, final UserRole role, final UserStatus status,
      final Pageable pageable) {
    return this.userRepository.findAll(
        Specification.where(UserSpecs.matches(q)).and(UserSpecs.role(role)).and(UserSpecs.status(status)),
        pageable).map(UserMapper::toDTO);
  }

  @Override
  public int getTokenVersion(final UUID id) {
    return this.userRepository.findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", id))
        .getTokenVersion();
  }

  @Override
  public Map<UUID, UserDTO> getUsersByIds(final List<UUID> ids) {
    return this.userRepository.findAllById(ids).stream()
        .collect(Collectors.toMap(User::getId, UserMapper::toDTO));
  }

  @Override
  @Transactional
  public UserDTO updateUserRole(final UUID actorId, final UUID targetId, final UserRole role) {
    if (actorId.equals(targetId)) {
      throw new BusinessException("You cannot change your own role");
    }
    this.requireActiveAdmin(actorId);
    final User user = this.userRepository.findById(targetId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetId));
    if (role == UserRole.ROLE_AIRLINE_STAFF && user.getRole() != role) {
      throw new BusinessException("Airline staff accounts are created by the airline owner");
    }
    if (user.getRole() != role) {
      final UserRole previousRole = user.getRole();
      user.setRole(role);
      user.setAirlineId(null);
      user.setTokenVersion(user.getTokenVersion() + 1);
      this.audit(actorId, "USER_ROLE_CHANGED", targetId, Map.of("from", previousRole.name(), "to", role.name()));
      log.info("User role changed: userId={} role={} actorId={}", targetId, role, actorId);
    }
    return UserMapper.toDTO(this.userRepository.save(user));
  }

  @Override
  @Transactional
  public UserDTO updateUserStatus(final UUID actorId, final UUID targetId, final UserStatus status) {
    if (actorId.equals(targetId)) {
      throw new BusinessException("You cannot change your own account status");
    }
    this.requireActiveAdmin(actorId);
    final User user = this.userRepository.findById(targetId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetId));
    if (user.getStatus() != status) {
      user.setStatus(status);
      if (status == UserStatus.LOCKED) {
        user.setTokenVersion(user.getTokenVersion() + 1);
      }
      this.audit(actorId, status == UserStatus.LOCKED ? "USER_LOCKED" : "USER_UNLOCKED", targetId, Map.of());
      log.info("User status changed: userId={} status={} actorId={}", targetId, status, actorId);
    }
    return UserMapper.toDTO(this.userRepository.save(user));
  }

  @Override
  @Transactional
  public UserDTO updateProfile(final UUID userId, final UpdateProfileRequest request) {
    final User user = this.userRepository.findById(userId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
    user.setFullName(request.getFullName().trim());
    user.setPhone(request.getPhone() == null || request.getPhone().isBlank() ? null : request.getPhone().trim());
    log.info("User profile updated: userId={}", userId);
    return UserMapper.toDTO(this.userRepository.save(user));
  }

  // JWT của admin vừa bị khoá/hạ quyền vẫn qua gateway tới khi hết hạn, nên kiểm lại người gọi trong DB. Khoá dòng các
  // admin đang hoạt động để hai admin khoá/hạ quyền nhau cùng lúc thì giao dịch sau đọc lại kết quả của giao dịch trước.
  // Người gọi (khác đích) còn hoạt động nên sau thay đổi luôn còn ít nhất một admin.
  private void requireActiveAdmin(final UUID actorId) {
    final boolean active = this.userRepository.findByRoleAndStatus(UserRole.ROLE_SYSTEM_ADMIN, UserStatus.ACTIVE)
        .stream().anyMatch(admin -> actorId.equals(admin.getId()));
    if (!active) {
      throw new BusinessException("Your admin account is no longer active");
    }
  }

  @Override
  @Transactional
  public CreatedUserResponse createUser(final UUID actorId, final CreateUserRequest request) {
    if (request.getRole() == UserRole.ROLE_USER) {
      throw new BusinessException("Customers register themselves; only owner or admin accounts can be created here");
    }
    if (request.getRole() == UserRole.ROLE_AIRLINE_STAFF) {
      throw new BusinessException("Airline staff accounts are created by the airline owner");
    }
    final String email = request.getEmail().trim();
    if (this.userRepository.existsByEmail(email)) {
      throw new BusinessException("Email already registered");
    }
    final String temporaryPassword = generateTemporaryPassword();
    final User saved = this.userRepository.save(User.builder()
        .email(email)
        .fullName(request.getFullName().trim())
        .phone(request.getPhone())
        .password(this.passwordEncoder.encode(temporaryPassword))
        .role(request.getRole())
        .mustChangePassword(true)
        .build());
    this.audit(actorId, "USER_CREATED", saved.getId(), Map.of("email", saved.getEmail(), "role", saved.getRole().name()));
    // Không log mật khẩu tạm.
    log.info("User created by admin: userId={} role={} actorId={}", saved.getId(), saved.getRole(), actorId);
    return new CreatedUserResponse(UserMapper.toDTO(saved), temporaryPassword);
  }

  @Override
  @Transactional
  public CreatedUserResponse resetPassword(final UUID actorId, final UUID targetId) {
    if (actorId.equals(targetId)) {
      throw new BusinessException("Use change password to update your own password");
    }
    final User user = this.userRepository.findById(targetId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetId));
    final String temporaryPassword = generateTemporaryPassword();
    user.setPassword(this.passwordEncoder.encode(temporaryPassword));
    user.setMustChangePassword(true);
    user.setTokenVersion(user.getTokenVersion() + 1);
    this.audit(actorId, "USER_PASSWORD_RESET", targetId, Map.of());
    log.info("User password reset by admin: userId={} actorId={}", targetId, actorId);
    return new CreatedUserResponse(UserMapper.toDTO(this.userRepository.save(user)), temporaryPassword);
  }

  // Cả bốn thao tác ghi ở đây chỉ ADMIN gọi được (gateway và SecurityConfig), nên vai trò người thực hiện cố định.
  private void audit(final UUID actorId, final String action, final UUID targetId, final Map<String, String> detail) {
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN, action, "USER",
        targetId, null, detail));
  }

  static String generateTemporaryPassword() {
    final StringBuilder password = new StringBuilder(PASSWORD_LENGTH);
    for (int i = 0; i < PASSWORD_LENGTH; i++) {
      password.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
    }
    return password.toString();
  }
}
