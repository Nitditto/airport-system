package com.nitditto.repository.spec;

import com.nitditto.model.Notification;
import com.nitditto.service.NotificationFilter;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

public final class NotificationSpecs {

  private NotificationSpecs() {
  }

  public static Specification<Notification> forAdmin(final NotificationFilter filter) {
    return (root, query, cb) -> {
      final List<Predicate> predicates = new ArrayList<>();
      if (filter.status() != null) {
        predicates.add(cb.equal(root.get("status"), filter.status()));
      }
      if (filter.type() != null) {
        predicates.add(cb.equal(root.get("type"), filter.type()));
      }
      if (filter.bookingId() != null) {
        predicates.add(cb.equal(root.get("bookingId"), filter.bookingId()));
      }
      if (filter.recipient() != null && !filter.recipient().isBlank()) {
        predicates.add(cb.like(cb.lower(root.get("recipient")),
            "%" + filter.recipient().trim().toLowerCase(Locale.ROOT) + "%"));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
