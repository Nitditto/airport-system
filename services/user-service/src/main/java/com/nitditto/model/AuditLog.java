package com.nitditto.model;

import com.nitditto.converter.StringMapConverter;
import com.nitditto.entity.BaseEntity;
import com.nitditto.enums.UserRole;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "audit_events",
    uniqueConstraints = @UniqueConstraint(name = "uk_audit_events_event_id", columnNames = "event_id"),
    indexes = {
        @Index(name = "idx_audit_events_actor", columnList = "actor_id"),
        @Index(name = "idx_audit_events_resource", columnList = "resource_type, resource_id"),
        @Index(name = "idx_audit_events_action", columnList = "action"),
        @Index(name = "idx_audit_events_occurred_at", columnList = "occurred_at")
    })
public class AuditLog extends BaseEntity {

  @JdbcTypeCode(SqlTypes.BINARY)
  @Column(name = "event_id", columnDefinition = "binary(16)", nullable = false, updatable = false)
  private UUID eventId;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  @JdbcTypeCode(SqlTypes.BINARY)
  @Column(name = "actor_id", columnDefinition = "binary(16)", nullable = false)
  private UUID actorId;

  @Enumerated(EnumType.STRING)
  @Column(name = "actor_role", nullable = false, length = 32)
  private UserRole actorRole;

  @Column(nullable = false, length = 64)
  private String action;

  @Column(name = "resource_type", nullable = false, length = 48)
  private String resourceType;

  @JdbcTypeCode(SqlTypes.BINARY)
  @Column(name = "resource_id", columnDefinition = "binary(16)")
  private UUID resourceId;

  @JdbcTypeCode(SqlTypes.BINARY)
  @Column(name = "airline_id", columnDefinition = "binary(16)")
  private UUID airlineId;

  @Convert(converter = StringMapConverter.class)
  @Column(columnDefinition = "text")
  private Map<String, String> detail;
}
