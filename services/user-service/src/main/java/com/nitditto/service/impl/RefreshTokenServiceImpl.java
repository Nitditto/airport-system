package com.nitditto.service.impl;

import com.nitditto.enums.UserStatus;
import com.nitditto.model.RefreshToken;
import com.nitditto.model.User;
import com.nitditto.repository.RefreshTokenRepository;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.RefreshTokenService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
public class RefreshTokenServiceImpl implements RefreshTokenService {

  private static final String INVALID = "Invalid refresh token";
  private static final int TOKEN_BYTES = 32;

  private final RefreshTokenRepository refreshTokenRepository;
  private final UserRepository userRepository;
  private final Clock clock;
  private final Duration ttl;
  private final SecureRandom random = new SecureRandom();

  public RefreshTokenServiceImpl(final RefreshTokenRepository refreshTokenRepository,
      final UserRepository userRepository, final Clock clock,
      @Value("${jwt.refresh-ttl-days:7}") final long ttlDays) {
    this.refreshTokenRepository = refreshTokenRepository;
    this.userRepository = userRepository;
    this.clock = clock;
    this.ttl = Duration.ofDays(ttlDays);
  }

  @Override
  @Transactional
  public String issue(final User user) {
    final Instant now = this.clock.instant();
    this.refreshTokenRepository.deleteExpiredByUserId(user.getId(), now);
    final byte[] bytes = new byte[TOKEN_BYTES];
    this.random.nextBytes(bytes);
    final String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    this.refreshTokenRepository.save(RefreshToken.builder()
        .userId(user.getId())
        .tokenHash(hash(raw))
        .tokenVersion(user.getTokenVersion())
        .expiresAt(now.plus(this.ttl))
        .build());
    return raw;
  }

  // noRollbackFor: việc thu hồi hàng loạt khi phát hiện dùng lại token phải được commit dù ném lỗi 401.
  @Override
  @Transactional(noRollbackFor = BadCredentialsException.class)
  public User consume(final String rawToken) {
    final Instant now = this.clock.instant();
    final RefreshToken token = this.refreshTokenRepository.findByTokenHash(hash(rawToken))
        .orElseThrow(() -> new BadCredentialsException(INVALID));
    if (token.getRevokedAt() != null) {
      log.warn("Refresh token reuse detected, revoking all sessions: userId={}", token.getUserId());
      this.refreshTokenRepository.revokeAllByUserId(token.getUserId(), now);
      throw new BadCredentialsException(INVALID);
    }
    final User user = this.userRepository.findById(token.getUserId()).orElse(null);
    if (token.getExpiresAt().isBefore(now) || user == null || user.getStatus() == UserStatus.LOCKED
        || user.getTokenVersion() != token.getTokenVersion()) {
      token.setRevokedAt(now);
      this.refreshTokenRepository.save(token);
      throw new BadCredentialsException(INVALID);
    }
    token.setRevokedAt(now);
    this.refreshTokenRepository.save(token);
    return user;
  }

  @Override
  @Transactional
  public void revoke(final String rawToken) {
    this.refreshTokenRepository.findByTokenHash(hash(rawToken)).ifPresent(token -> {
      if (token.getRevokedAt() == null) {
        token.setRevokedAt(this.clock.instant());
        this.refreshTokenRepository.save(token);
      }
    });
  }

  private static String hash(final String raw) {
    try {
      return HexFormat.of().formatHex(
          MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
