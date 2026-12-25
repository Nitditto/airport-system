package com.nitditto.service.impl;

import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.PasswordResetToken;
import com.nitditto.model.User;
import com.nitditto.payload.event.PasswordResetRequestedEvent;
import com.nitditto.repository.PasswordResetTokenRepository;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.PasswordResetService;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class PasswordResetServiceImpl implements PasswordResetService {

  static final Duration TTL = Duration.ofMinutes(30);
  static final int MAX_REQUESTS_PER_HOUR = 3;
  private static final String INVALID = "Reset link is invalid or has expired";
  private static final int TOKEN_BYTES = 32;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final PasswordResetTokenRepository tokenRepository;
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Override
  public void requestReset(final String email) {
    final User user = this.userRepository.findByEmail(email.trim());
    if (user == null || user.getStatus() == UserStatus.LOCKED) {
      return;
    }
    final Instant now = this.clock.instant();
    if (this.tokenRepository.countByUserIdAndCreatedAtAfter(user.getId(), now.minus(Duration.ofHours(1)))
        >= MAX_REQUESTS_PER_HOUR) {
      log.warn("Password reset rate limited: userId={}", user.getId());
      return;
    }
    final byte[] bytes = new byte[TOKEN_BYTES];
    RANDOM.nextBytes(bytes);
    final String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    final Instant expiresAt = now.plus(TTL);
    this.tokenRepository.save(PasswordResetToken.builder()
        .userId(user.getId())
        .tokenHash(RefreshTokenServiceImpl.hash(raw))
        .expiresAt(expiresAt)
        .build());
    this.events.publishEvent(PasswordResetRequestedEvent.of(now, user.getId(), user.getEmail(), user.getFullName(),
        raw, expiresAt));
    log.info("Password reset requested: userId={}", user.getId());
  }

  @Override
  public void resetPassword(final String token, final String newPassword) {
    final Instant now = this.clock.instant();
    final PasswordResetToken resetToken = this.tokenRepository.findByTokenHash(RefreshTokenServiceImpl.hash(token))
        .filter(t -> t.getUsedAt() == null && t.getExpiresAt().isAfter(now))
        .orElseThrow(() -> new BusinessException(INVALID));
    final User user = this.userRepository.findById(resetToken.getUserId())
        .filter(u -> u.getStatus() != UserStatus.LOCKED)
        .orElseThrow(() -> new BusinessException(INVALID));
    user.setPassword(this.passwordEncoder.encode(newPassword));
    user.setMustChangePassword(false);
    // Tăng tokenVersion: JWT và refresh token cũ (kể cả của kẻ đã chiếm tài khoản) hết hiệu lực.
    user.setTokenVersion(user.getTokenVersion() + 1);
    this.userRepository.save(user);
    this.tokenRepository.invalidateAllByUserId(user.getId(), now);
    log.info("Password reset completed: userId={}", user.getId());
  }
}
