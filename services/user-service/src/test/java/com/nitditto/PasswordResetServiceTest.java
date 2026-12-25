package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.PasswordResetToken;
import com.nitditto.model.User;
import com.nitditto.payload.event.PasswordResetRequestedEvent;
import com.nitditto.repository.PasswordResetTokenRepository;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.impl.PasswordResetServiceImpl;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-10T08:00:00Z");

  @Mock
  private PasswordResetTokenRepository tokenRepository;
  @Mock
  private UserRepository userRepository;
  @Mock
  private PasswordEncoder passwordEncoder;
  @Mock
  private ApplicationEventPublisher events;

  private PasswordResetServiceImpl service;
  private User user;

  @BeforeEach
  void setUp() {
    this.service = new PasswordResetServiceImpl(this.tokenRepository, this.userRepository, this.passwordEncoder,
        this.events, Clock.fixed(NOW, ZoneOffset.UTC));
    this.user = User.builder().fullName("An").email("an@x.vn").password("old-hash").role(UserRole.ROLE_USER)
        .status(UserStatus.ACTIVE).build();
    this.user.setId(UUID.randomUUID());
  }

  @Test
  void requestReset_storesOnlyTheHash_andSendsTheRawTokenInTheEvent() {
    when(this.userRepository.findByEmail("an@x.vn")).thenReturn(this.user);

    this.service.requestReset(" an@x.vn ");

    final ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
    verify(this.tokenRepository).save(saved.capture());
    final ArgumentCaptor<PasswordResetRequestedEvent> event = ArgumentCaptor.forClass(PasswordResetRequestedEvent.class);
    verify(this.events).publishEvent(event.capture());
    assertThat(saved.getValue().getTokenHash()).hasSize(64).isNotEqualTo(event.getValue().resetToken());
    assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
    assertThat(event.getValue().email()).isEqualTo("an@x.vn");
    assertThat(event.getValue().toString()).doesNotContain(event.getValue().resetToken());
  }

  @Test
  void requestReset_unknownEmail_orTooManyRequests_doesNothingVisible() {
    when(this.userRepository.findByEmail("none@x.vn")).thenReturn(null);
    this.service.requestReset("none@x.vn");

    when(this.userRepository.findByEmail("an@x.vn")).thenReturn(this.user);
    when(this.tokenRepository.countByUserIdAndCreatedAtAfter(this.user.getId(), NOW.minus(Duration.ofHours(1))))
        .thenReturn(3L);
    this.service.requestReset("an@x.vn");

    verify(this.tokenRepository, never()).save(any());
    verify(this.events, never()).publishEvent(any(Object.class));
  }

  @Test
  void resetPassword_setsNewHash_bumpsTokenVersion_andInvalidatesOtherLinks() {
    final PasswordResetToken token = PasswordResetToken.builder().userId(this.user.getId()).tokenHash("h")
        .expiresAt(NOW.plusSeconds(60)).build();
    when(this.tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
    when(this.userRepository.findById(this.user.getId())).thenReturn(Optional.of(this.user));
    when(this.passwordEncoder.encode("NewPass123")).thenReturn("new-hash");

    this.service.resetPassword("raw", "NewPass123");

    assertThat(this.user.getPassword()).isEqualTo("new-hash");
    assertThat(this.user.getTokenVersion()).isEqualTo(1);
    verify(this.tokenRepository).invalidateAllByUserId(this.user.getId(), NOW);
  }

  @Test
  void resetPassword_usedOrExpiredLink_isRejected() {
    final PasswordResetToken used = PasswordResetToken.builder().userId(this.user.getId()).tokenHash("h")
        .expiresAt(NOW.plusSeconds(60)).usedAt(NOW.minusSeconds(5)).build();
    final PasswordResetToken expired = PasswordResetToken.builder().userId(this.user.getId()).tokenHash("h")
        .expiresAt(NOW.minusSeconds(1)).build();
    when(this.tokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(used), Optional.of(expired),
        Optional.empty());

    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> this.service.resetPassword("raw", "NewPass123")).isInstanceOf(BusinessException.class);
    }
    verify(this.userRepository, never()).save(any());
  }
}
