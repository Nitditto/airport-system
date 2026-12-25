package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.request.CreateUserRequest;
import com.nitditto.payload.request.UpdateProfileRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.impl.UserServiceImpl;
import com.nitditto.enums.UserStatus;
import com.nitditto.payload.event.AuditEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

  @Mock
  private UserRepository userRepository;
  @Mock
  private PasswordEncoder passwordEncoder;
  @Mock
  private ApplicationEventPublisher events;
  @Spy
  private Clock clock = Clock.fixed(Instant.parse("2026-12-24T01:00:00Z"), ZoneOffset.UTC);
  @InjectMocks
  private UserServiceImpl service;

  private final UUID actorId = UUID.randomUUID();
  private final UUID targetId = UUID.randomUUID();
  private User target;

  @BeforeEach
  void setUp() {
    this.target = User.builder().fullName("T").email("t@x.vn").password("x").role(UserRole.ROLE_USER).build();
    final User actor = User.builder().fullName("A").email("a@x.vn").password("x").role(UserRole.ROLE_SYSTEM_ADMIN)
        .build();
    actor.setId(this.actorId);
    lenient().when(this.userRepository.findByRoleAndStatus(UserRole.ROLE_SYSTEM_ADMIN, UserStatus.ACTIVE))
        .thenReturn(List.of(actor));
  }

  @Test
  void updateProfile_trimsName_andStoresBlankPhoneAsNull() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.updateProfile(this.targetId, new UpdateProfileRequest("  Nguyễn An ", "  "));

    assertThat(this.target.getFullName()).isEqualTo("Nguyễn An");
    assertThat(this.target.getPhone()).isNull();
    assertThat(this.target.getEmail()).isEqualTo("t@x.vn");
  }

  @Test
  void adminWhoIsNoLongerActive_cannotLockOrDemoteOthers() {
    // Admin đã bị khoá/hạ quyền nhưng còn JWT cũ: không còn trong danh sách admin hoạt động.
    when(this.userRepository.findByRoleAndStatus(UserRole.ROLE_SYSTEM_ADMIN, UserStatus.ACTIVE))
        .thenReturn(List.of(this.target));

    assertThatThrownBy(() -> this.service.updateUserStatus(this.actorId, this.targetId, UserStatus.LOCKED))
        .isInstanceOf(BusinessException.class).hasMessageContaining("no longer active");
    assertThatThrownBy(() -> this.service.updateUserRole(this.actorId, this.targetId, UserRole.ROLE_USER))
        .isInstanceOf(BusinessException.class).hasMessageContaining("no longer active");
    verify(this.userRepository, never()).save(any());
    verify(this.events, never()).publishEvent(any(Object.class));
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

  private AuditEvent publishedAudit() {
    final ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(this.events).publishEvent(captor.capture());
    return (AuditEvent) captor.getValue();
  }

  @Test
  void updateUserRole_recordsAuditEventWithOldAndNewRole() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.updateUserRole(this.actorId, this.targetId, UserRole.ROLE_AIRLINE_OWNER);

    final AuditEvent event = publishedAudit();
    assertThat(event.action()).isEqualTo("USER_ROLE_CHANGED");
    assertThat(event.actorId()).isEqualTo(this.actorId);
    assertThat(event.actorRole()).isEqualTo(UserRole.ROLE_SYSTEM_ADMIN);
    assertThat(event.resourceType()).isEqualTo("USER");
    assertThat(event.resourceId()).isEqualTo(this.targetId);
    assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-24T01:00:00Z"));
    assertThat(event.detail()).containsEntry("from", "ROLE_USER").containsEntry("to", "ROLE_AIRLINE_OWNER");
  }

  @Test
  void noAuditEventWhenNothingChanged() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.updateUserRole(this.actorId, this.targetId, UserRole.ROLE_USER);
    this.service.updateUserStatus(this.actorId, this.targetId, UserStatus.ACTIVE);

    verify(this.events, never()).publishEvent(any(Object.class));
  }

  @Test
  void updateUserStatus_recordsLockAndUnlock() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.updateUserStatus(this.actorId, this.targetId, UserStatus.LOCKED);
    this.service.updateUserStatus(this.actorId, this.targetId, UserStatus.ACTIVE);

    final ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(this.events, times(2)).publishEvent(captor.capture());
    assertThat(captor.getAllValues()).extracting(e -> ((AuditEvent) e).action())
        .containsExactly("USER_LOCKED", "USER_UNLOCKED");
  }

  @Test
  void createUser_recordsAuditEventWithoutThePassword() {
    when(this.passwordEncoder.encode(anyString())).thenReturn("hash");
    when(this.userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

    final CreatedUserResponse created = this.service.createUser(this.actorId,
        new CreateUserRequest("A", "a@x.vn", null, UserRole.ROLE_AIRLINE_OWNER));

    final AuditEvent event = publishedAudit();
    assertThat(event.action()).isEqualTo("USER_CREATED");
    assertThat(event.detail()).containsEntry("email", "a@x.vn").containsEntry("role", "ROLE_AIRLINE_OWNER");
    assertThat(event.detail().values()).doesNotContain(created.getTemporaryPassword());
  }

  @Test
  void resetPassword_recordsAuditEvent() {
    when(this.userRepository.findById(this.targetId)).thenReturn(Optional.of(this.target));
    when(this.passwordEncoder.encode(anyString())).thenReturn("hash");
    when(this.userRepository.save(this.target)).thenReturn(this.target);

    this.service.resetPassword(this.actorId, this.targetId);

    final AuditEvent event = publishedAudit();
    assertThat(event.action()).isEqualTo("USER_PASSWORD_RESET");
    assertThat(event.resourceId()).isEqualTo(this.targetId);
  }

  @Test
  void rejectedActionsRecordNothing() {
    assertThatThrownBy(() -> this.service.resetPassword(this.actorId, this.actorId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.service.updateUserRole(this.actorId, this.actorId, UserRole.ROLE_USER))
        .isInstanceOf(BusinessException.class);

    verify(this.events, never()).publishEvent(any(Object.class));
  }
}
