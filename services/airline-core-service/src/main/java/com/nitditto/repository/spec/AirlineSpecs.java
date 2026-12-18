package com.nitditto.repository.spec;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.model.Airline;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

public final class AirlineSpecs {

  private AirlineSpecs() {
  }

  public static Specification<Airline> status(final AirlineStatus status) {
    return (root, query, cb) -> status == null ? null : cb.equal(root.get("status"), status);
  }

  /** Tên / mã IATA / mã ICAO chứa {@code q}, không phân biệt hoa thường. */
  public static Specification<Airline> matches(final String q) {
    if (q == null || q.isBlank()) {
      return (root, query, cb) -> null;
    }
    final String pattern = "%" + q.trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_")
        + "%";
    return (root, query, cb) -> cb.or(
        cb.like(cb.lower(root.get("name")), pattern, '!'),
        cb.like(cb.lower(root.get("iataCode")), pattern, '!'),
        cb.like(cb.lower(root.get("icaoCode")), pattern, '!'));
  }
}
