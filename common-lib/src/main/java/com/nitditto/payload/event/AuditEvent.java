package com.nitditto.payload.event;

import com.nitditto.enums.UserRole;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Integration event: một thao tác ghi của admin (topic {@code kafka.topics.audit-event-recorded}, key = {@code resourceId}).
 * {@code detail} chỉ mang vài cặp chuỗi ngắn để người đọc hiểu thao tác; {@link #of} bỏ mọi khoá trông giống bí mật.
 */
public record AuditEvent(
    UUID eventId,
    Instant occurredAt,
    UUID actorId,
    UserRole actorRole,
    String action,
    String resourceType,
    UUID resourceId,
    UUID airlineId,
    Map<String, String> detail) {

  static final int MAX_DETAIL_ENTRIES = 20;
  static final int MAX_VALUE_LENGTH = 200;
  private static final List<String> SECRET_KEY_PARTS =
      List.of("password", "token", "secret", "card", "cvv", "otp", "authorization");

  public static AuditEvent of(final Instant occurredAt, final UUID actorId, final UserRole actorRole,
      final String action, final String resourceType, final UUID resourceId, final UUID airlineId,
      final Map<String, String> detail) {
    return new AuditEvent(EventIds.newEventId(), occurredAt, actorId, actorRole, action, resourceType, resourceId,
        airlineId, sanitize(detail));
  }

  static Map<String, String> sanitize(final Map<String, String> detail) {
    final Map<String, String> clean = new LinkedHashMap<>();
    if (detail == null) {
      return clean;
    }
    for (final Map.Entry<String, String> entry : detail.entrySet()) {
      if (clean.size() >= MAX_DETAIL_ENTRIES) {
        break;
      }
      final String key = entry.getKey();
      if (key == null || entry.getValue() == null || isSecret(key)) {
        continue;
      }
      final String value = entry.getValue();
      clean.put(key, value.length() > MAX_VALUE_LENGTH ? value.substring(0, MAX_VALUE_LENGTH) : value);
    }
    return clean;
  }

  private static boolean isSecret(final String key) {
    final String lower = key.toLowerCase(Locale.ROOT);
    return SECRET_KEY_PARTS.stream().anyMatch(lower::contains);
  }
}
