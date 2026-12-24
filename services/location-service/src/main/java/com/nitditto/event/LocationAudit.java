package com.nitditto.event;

import com.nitditto.enums.UserRole;
import com.nitditto.payload.event.AuditEvent;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Ghi nhật ký thao tác admin trên dữ liệu gốc; AuditEventProducer gửi đi sau khi transaction commit. */
@Component
@RequiredArgsConstructor
public class LocationAudit {

  private final ApplicationEventPublisher events;
  private final Clock clock;

  public void record(final UUID actorId, final String action, final String resourceType, final UUID resourceId,
      final Map<String, String> detail) {
    // Gateway chỉ cho ADMIN ghi cities/airports (AccessPolicy), nên vai trò người làm luôn là admin.
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN, action,
        resourceType, resourceId, null, detail));
  }
}
