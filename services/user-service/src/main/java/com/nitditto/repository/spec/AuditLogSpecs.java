package com.nitditto.repository.spec;

import com.nitditto.model.AuditLog;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

public final class AuditLogSpecs {

  private AuditLogSpecs() {
  }

  public static Specification<AuditLog> actor(final UUID actorId) {
    return (root, query, cb) -> actorId == null ? null : cb.equal(root.get("actorId"), actorId);
  }

  public static Specification<AuditLog> action(final String action) {
    return (root, query, cb) -> action == null || action.isBlank() ? null : cb.equal(root.get("action"), action.trim());
  }

  public static Specification<AuditLog> resourceType(final String resourceType) {
    return (root, query, cb) ->
        resourceType == null || resourceType.isBlank() ? null : cb.equal(root.get("resourceType"), resourceType.trim());
  }

  public static Specification<AuditLog> resourceId(final UUID resourceId) {
    return (root, query, cb) -> resourceId == null ? null : cb.equal(root.get("resourceId"), resourceId);
  }

  public static Specification<AuditLog> from(final Instant from) {
    return (root, query, cb) -> from == null ? null : cb.greaterThanOrEqualTo(root.get("occurredAt"), from);
  }

  /** Cận trên loại trừ: {@code occurredAt < to}. */
  public static Specification<AuditLog> to(final Instant to) {
    return (root, query, cb) -> to == null ? null : cb.lessThan(root.get("occurredAt"), to);
  }
}
