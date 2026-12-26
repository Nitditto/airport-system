package com.nitditto.service.impl;

import com.nitditto.Mapper.UserMapper;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.request.CreateStaffRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.AirlineStaffService;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AirlineStaffServiceImpl implements AirlineStaffService {

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Override
  public Page<UserDTO> listStaff(final UUID airlineId, final Pageable pageable) {
    return this.userRepository.findByAirlineIdAndRole(airlineId, UserRole.ROLE_AIRLINE_STAFF, pageable)
        .map(UserMapper::toDTO);
  }

  @Override
  @Transactional
  public CreatedUserResponse createStaff(final UUID ownerId, final UUID airlineId, final CreateStaffRequest request) {
    final String email = request.email().trim();
    if (this.userRepository.existsByEmail(email)) {
      throw new BusinessException("Email already registered");
    }
    final String temporaryPassword = UserServiceImpl.generateTemporaryPassword();
    final User saved = this.userRepository.save(User.builder()
        .email(email)
        .fullName(request.fullName().trim())
        .phone(request.phone() == null || request.phone().isBlank() ? null : request.phone().trim())
        .password(this.passwordEncoder.encode(temporaryPassword))
        .role(UserRole.ROLE_AIRLINE_STAFF)
        .airlineId(airlineId)
        .mustChangePassword(true)
        .build());
    this.audit(ownerId, airlineId, "STAFF_CREATED", saved.getId(), Map.of("email", saved.getEmail()));
    log.info("Airline staff created: userId={} airlineId={} ownerId={}", saved.getId(), airlineId, ownerId);
    return new CreatedUserResponse(UserMapper.toDTO(saved), temporaryPassword);
  }

  @Override
  @Transactional
  public UserDTO updateStaffStatus(final UUID ownerId, final UUID airlineId, final UUID staffId,
      final UserStatus status) {
    final User staff = this.userRepository.findByIdAndAirlineIdAndRole(staffId, airlineId, UserRole.ROLE_AIRLINE_STAFF)
        .orElseThrow(() -> new ResourceNotFoundException("Staff", "id", staffId));
    if (staff.getStatus() != status) {
      staff.setStatus(status);
      if (status == UserStatus.LOCKED) {
        staff.setTokenVersion(staff.getTokenVersion() + 1);
      }
      this.audit(ownerId, airlineId, status == UserStatus.LOCKED ? "STAFF_LOCKED" : "STAFF_UNLOCKED", staffId,
          Map.of());
      log.info("Airline staff status changed: userId={} status={} ownerId={}", staffId, status, ownerId);
    }
    return UserMapper.toDTO(this.userRepository.save(staff));
  }

  private void audit(final UUID ownerId, final UUID airlineId, final String action, final UUID targetId,
      final Map<String, String> detail) {
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), ownerId, UserRole.ROLE_AIRLINE_OWNER, action, "USER",
        targetId, airlineId, detail));
  }
}
