package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.config.JwtProvider;
import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.User;
import com.nitditto.payload.response.AuthResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.CustomUserDetailsService;
import com.nitditto.service.RefreshTokenService;
import com.nitditto.service.impl.AuthServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceChangePasswordTest {

  @Mock
  private UserRepository userRepository;
  @Mock
  private PasswordEncoder passwordEncoder;
  @Mock
  private JwtProvider jwtProvider;
  @Mock
  private CustomUserDetailsService customUserDetailsService;
  @Mock
  private RefreshTokenService refreshTokenService;
  @InjectMocks
  private AuthServiceImpl service;

  private final UUID userId = UUID.randomUUID();
  private User user;

  @BeforeEach
  void setUp() {
    this.user = User.builder().fullName("O").email("o@x.vn").password("old-hash").role(UserRole.ROLE_AIRLINE_OWNER)
        .mustChangePassword(true).build();
  }

  @Test
  void changePassword_updatesHash_clearsFlag_andIssuesNewSession() {
    when(this.userRepository.findById(this.userId)).thenReturn(Optional.of(this.user));
    when(this.passwordEncoder.matches("Temp#Pass1234", "old-hash")).thenReturn(true);
    when(this.passwordEncoder.encode("NewPass123")).thenReturn("new-hash");
    // user chưa persist nên id còn null: dùng any() thay cho any(UUID.class)
    when(this.jwtProvider.generateToken(any(Authentication.class), any(), anyInt(), any())).thenReturn("jwt");
    when(this.refreshTokenService.issue(this.user)).thenReturn("refresh");

    final AuthResponse response = this.service.changePassword(this.userId, "Temp#Pass1234", "NewPass123");

    assertThat(this.user.getPassword()).isEqualTo("new-hash");
    assertThat(this.user.isMustChangePassword()).isFalse();
    assertThat(this.user.getTokenVersion()).isEqualTo(1);
    assertThat(response.getJwt()).isEqualTo("jwt");
    assertThat(response.getRefreshToken()).isEqualTo("refresh");
    assertThat(response.getUser().getMustChangePassword()).isFalse();
  }

  @Test
  void changePassword_rejectsWrongCurrentPassword_withoutChangingAnything() {
    when(this.userRepository.findById(this.userId)).thenReturn(Optional.of(this.user));
    when(this.passwordEncoder.matches("wrong", "old-hash")).thenReturn(false);

    assertThatThrownBy(() -> this.service.changePassword(this.userId, "wrong", "NewPass123"))
        .isInstanceOf(BusinessException.class).hasMessageContaining("incorrect");
    assertThat(this.user.getPassword()).isEqualTo("old-hash");
    assertThat(this.user.getTokenVersion()).isZero();
    verify(this.userRepository, never()).save(any(User.class));
  }

  @Test
  void changePassword_rejectsReusingTheCurrentPassword() {
    when(this.userRepository.findById(this.userId)).thenReturn(Optional.of(this.user));
    when(this.passwordEncoder.matches("Same#Pass1", "old-hash")).thenReturn(true);

    assertThatThrownBy(() -> this.service.changePassword(this.userId, "Same#Pass1", "Same#Pass1"))
        .isInstanceOf(BusinessException.class).hasMessageContaining("different");
    verify(this.userRepository, never()).save(any(User.class));
  }
}
