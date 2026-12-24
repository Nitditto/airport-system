package com.nitditto.repository.spec;

import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.model.Payment;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

public final class PaymentSpecs {

  private PaymentSpecs() {
  }

  public static Specification<Payment> status(final PaymentStatus status) {
    return (root, query, cb) -> status == null ? null : cb.equal(root.get("status"), status);
  }

  public static Specification<Payment> provider(final PaymentGateway provider) {
    return (root, query, cb) -> provider == null ? null : cb.equal(root.get("provider"), provider);
  }

  public static Specification<Payment> bookingId(final UUID bookingId) {
    return (root, query, cb) -> bookingId == null ? null : cb.equal(root.get("bookingId"), bookingId);
  }

  public static Specification<Payment> refunded(final Boolean refunded) {
    return (root, query, cb) -> refunded == null ? null
        : refunded ? cb.isNotNull(root.get("refundId")) : cb.isNull(root.get("refundId"));
  }

  /** Nửa mở [from, to) theo thời điểm tạo payment. */
  public static Specification<Payment> createdFrom(final Instant from) {
    return (root, query, cb) -> from == null ? null : cb.greaterThanOrEqualTo(root.get("createdAt"), from);
  }

  public static Specification<Payment> createdBefore(final Instant to) {
    return (root, query, cb) -> to == null ? null : cb.lessThan(root.get("createdAt"), to);
  }
}
