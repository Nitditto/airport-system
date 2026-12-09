package com.nitditto.repository.spec;

import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.model.User;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

public final class UserSpecs {

  private UserSpecs() {
  }

  public static Specification<User> role(final UserRole role) {
    return (root, query, cb) -> role == null ? null : cb.equal(root.get("role"), role);
  }

  public static Specification<User> status(final UserStatus status) {
    return (root, query, cb) -> status == null ? null : cb.equal(root.get("status"), status);
  }

  /** Tên hoặc email chứa {@code q}, không phân biệt hoa thường. */
  public static Specification<User> matches(final String q) {
    if (q == null || q.isBlank()) {
      return (root, query, cb) -> null;
    }
    final String pattern = "%" + q.trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_")
        + "%";
    return (root, query, cb) -> cb.or(
        cb.like(cb.lower(root.get("fullName")), pattern, '!'),
        cb.like(cb.lower(root.get("email")), pattern, '!'));
  }
}
