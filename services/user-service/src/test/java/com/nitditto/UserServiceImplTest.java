package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.request.CreateUserRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.impl.UserServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

  @Mock
  private UserRepository userRepository;
  @Mock
  private PasswordEncoder passwordEncoder;
  @InjectMocks
  private UserServiceImpl service;

  private final UUID actorId = UUID.randomUUID();
  private final UUID targetId = UUID.randomUUID();
  private User target;

  @BeforeEach
  void setUp() {
    this.target = User.builder().fullName("T").email("t@x.vn").password("x").role(UserRole.ROLE_USER).build();
  }

  @Test
  void updateUserRole_changesRole_andBumpsTokenVersion() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.updateUserRole(this.actorId, this.targetId, UserRole.ROLE_AIRLINE_OWNER);

    assertThat(this.target.getRole()).isEqualTo(UserRole.ROLE_AIRLINE_OWNER);
    assertThat(this.target.getTokenVersion()).isEqualTo(1);
  }

  @Test
  void updateUserRole_toSameRole_keepsTokenVersion() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.updateUserRole(this.actorId, this.targetId, UserRole.ROLE_USER);

    assertThat(this.target.getTokenVersion()).isZero();
  }

  @Test
  void updateUserRole_ofSelf_isRejected() {
    assertThatThrownBy(() -> this.service.updateUserRole(this.actorId, this.actorId, UserRole.ROLE_USER))
        .isInstanceOf(BusinessException.class);
    verify(this.userRepository, never()).save(any());
  }

  @Test
  void updateUserRole_ofUnknownUser_isNotFound() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.updateUserRole(this.actorId, this.targetId, UserRole.ROLE_USER))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void createUser_savesOwnerWithHashedTemporaryPassword_andReturnsPlaintextOnce() {
    when(this.userRepository.existsByEmail("o@x.vn")).thenReturn(false);
    when(this.passwordEncoder.encode(anyString())).thenAnswer(inv -> "hash:" + inv.getArgument(0));
    when(this.userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

    final CreatedUserResponse created = this.service.createUser(this.actorId,
        new CreateUserRequest(" Owner ", " o@x.vn ", null, UserRole.ROLE_AIRLINE_OWNER));

    assertThat(created.getTemporaryPassword()).hasSize(16);
    assertThat(created.getUser().getRole()).isEqualTo(UserRole.ROLE_AIRLINE_OWNER);
    assertThat(created.getUser().getEmail()).isEqualTo("o@x.vn");
    assertThat(created.getUser().getFullName()).isEqualTo("Owner");
    // Entity chỉ giữ bản băm, không bao giờ giữ mật khẩu gốc.
    org.mockito.ArgumentCaptor<User> saved = org.mockito.ArgumentCaptor.forClass(User.class);
    verify(this.userRepository).save(saved.capture());
    assertThat(saved.getValue().getPassword()).isEqualTo("hash:" + created.getTemporaryPassword());
  }

  @Test
  void createUser_generatesDifferentPasswordEachTime() {
    when(this.userRepository.existsByEmail(anyString())).thenReturn(false);
    when(this.passwordEncoder.encode(anyString())).thenReturn("h");
    when(this.userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

    final String first = this.service.createUser(this.actorId,
        new CreateUserRequest("A", "a@x.vn", null, UserRole.ROLE_SYSTEM_ADMIN)).getTemporaryPassword();
    final String second = this.service.createUser(this.actorId,
        new CreateUserRequest("B", "b@x.vn", null, UserRole.ROLE_SYSTEM_ADMIN)).getTemporaryPassword();

    assertThat(first).isNotEqualTo(second);
  }

  @Test
  void createUser_rejectsCustomerRole_andDuplicateEmail() {
    assertThatThrownBy(() -> this.service.createUser(this.actorId,
        new CreateUserRequest("C", "c@x.vn", null, UserRole.ROLE_USER))).isInstanceOf(BusinessException.class);

    when(this.userRepository.existsByEmail("dup@x.vn")).thenReturn(true);
    assertThatThrownBy(() -> this.service.createUser(this.actorId,
        new CreateUserRequest("D", "dup@x.vn", null, UserRole.ROLE_AIRLINE_OWNER)))
        .isInstanceOf(BusinessException.class).hasMessageContaining("already registered");
    verify(this.userRepository, never()).save(any(User.class));
  }

  @Test
  void createUser_requiresPasswordChangeOnFirstLogin() {
    when(this.userRepository.existsByEmail(anyString())).thenReturn(false);
    when(this.passwordEncoder.encode(anyString())).thenReturn("h");
    when(this.userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

    final CreatedUserResponse created = this.service.createUser(this.actorId,
        new CreateUserRequest("A", "a@x.vn", null, UserRole.ROLE_AIRLINE_OWNER));

    assertThat(created.getUser().getMustChangePassword()).isTrue();
  }

  @Test
  void resetPassword_issuesTemporaryPassword_revokesSessions_andForcesChange() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.passwordEncoder.encode(anyString())).thenAnswer(inv -> "hash:" + inv.getArgument(0));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    final CreatedUserResponse reset = this.service.resetPassword(this.actorId, this.targetId);

    assertThat(reset.getTemporaryPassword()).hasSize(16);
    assertThat(this.target.getPassword()).isEqualTo("hash:" + reset.getTemporaryPassword());
    assertThat(this.target.isMustChangePassword()).isTrue();
    assertThat(this.target.getTokenVersion()).isEqualTo(1);
  }

  @Test
  void resetPassword_rejectsResettingOwnPassword() {
    assertThatThrownBy(() -> this.service.resetPassword(this.actorId, this.actorId))
        .isInstanceOf(BusinessException.class);
    verify(this.userRepository, never()).save(any(User.class));
  }
}
