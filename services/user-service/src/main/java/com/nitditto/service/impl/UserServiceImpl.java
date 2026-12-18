package com.nitditto.service.impl;

import com.nitditto.Mapper.UserMapper;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.repository.UserRepository;
import com.nitditto.repository.spec.UserSpecs;
import com.nitditto.service.UserService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

  private final UserRepository userRepository;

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
  public Map<UUID, UserDTO> getUsersByIds(final List<UUID> ids) {
    return this.userRepository.findAllById(ids).stream()
        .collect(Collectors.toMap(User::getId, UserMapper::toDTO));
  }

  @Override
  @Transactional
  public UserDTO updateUserRole(final UUID actorId, final UUID targetId, final UserRole role) {
    // Người gọi luôn là admin (gateway) khác đích, nên sau khi hạ quyền vẫn còn ít nhất một admin.
    if (actorId.equals(targetId)) {
      throw new BusinessException("You cannot change your own role");
    }
    final User user = this.userRepository.findById(targetId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetId));
    if (user.getRole() != role) {
      user.setRole(role);
      user.setTokenVersion(user.getTokenVersion() + 1);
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
    final User user = this.userRepository.findById(targetId)
        .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetId));
    if (user.getStatus() != status) {
      user.setStatus(status);
      if (status == UserStatus.LOCKED) {
        user.setTokenVersion(user.getTokenVersion() + 1);
      }
      log.info("User status changed: userId={} status={} actorId={}", targetId, status, actorId);
    }
    return UserMapper.toDTO(this.userRepository.save(user));
  }
}
