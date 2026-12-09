package com.nitditto.service.impl;

import com.nitditto.Mapper.UserMapper;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.UserService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
  public List<UserDTO> getAllUsers() {
    final List<User> users = this.userRepository.findAll();
    return UserMapper.toDTOList(users);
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
