package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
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

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

  @Mock
  private UserRepository userRepository;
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
}
