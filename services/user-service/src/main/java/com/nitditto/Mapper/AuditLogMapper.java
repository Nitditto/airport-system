package com.nitditto.Mapper;

import com.nitditto.model.AuditLog;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.AuditLogResponse;

public final class AuditLogMapper {

  private AuditLogMapper() {
  }

  public static AuditLog toEntity(final AuditEvent event) {
    return AuditLog.builder()
        .eventId(event.eventId())
        .occurredAt(event.occurredAt())
        .actorId(event.actorId())
        .actorRole(event.actorRole())
        .action(event.action())
        .resourceType(event.resourceType())
        .resourceId(event.resourceId())
        .airlineId(event.airlineId())
        .detail(event.detail())
        .build();
  }

  /** {@code actor} null khi tài khoản của người thực hiện không còn trong bảng users. */
  public static AuditLogResponse toResponse(final AuditLog log, final UserDTO actor) {
    return AuditLogResponse.builder()
        .id(log.getId())
        .occurredAt(log.getOccurredAt())
        .actorId(log.getActorId())
        .actorName(actor == null ? null : actor.getFullName())
        .actorEmail(actor == null ? null : actor.getEmail())
        .actorRole(log.getActorRole())
        .action(log.getAction())
        .resourceType(log.getResourceType())
        .resourceId(log.getResourceId())
        .airlineId(log.getAirlineId())
        .detail(log.getDetail())
        .build();
  }
}
