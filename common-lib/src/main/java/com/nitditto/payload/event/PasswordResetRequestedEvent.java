package com.nitditto.payload.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Integration event: người dùng xin đặt lại mật khẩu (topic {@code kafka.topics.password-reset-requested},
 * key = {@code userId}). notification-service gửi email chứa link. {@code resetToken} là token thô dùng một lần:
 * không ghi log, không lưu ở bên nhận; user-service chỉ lưu hash.
 */
public record PasswordResetRequestedEvent(
    UUID eventId,
    Instant occurredAt,
    UUID userId,
    String email,
    String fullName,
    String resetToken,
    Instant expiresAt) {

  // LoggingProducerListener của Spring Kafka in payload khi gửi lỗi: không để token lọt vào log.
  @Override
  public String toString() {
    return "PasswordResetRequestedEvent[eventId=" + this.eventId + ", userId=" + this.userId + ", expiresAt="
        + this.expiresAt + "]";
  }

  public static PasswordResetRequestedEvent of(final Instant now, final UUID userId, final String email,
      final String fullName, final String resetToken, final Instant expiresAt) {
    return new PasswordResetRequestedEvent(EventIds.newEventId(), now, userId, email, fullName, resetToken, expiresAt);
  }
}
