package com.nitditto.mapper;

import com.nitditto.payload.response.FlightInstanceResponse;
import java.time.Instant;
import java.time.ZoneId;

public final class FlightInstanceTimes {

  // Giờ bay lưu theo giờ địa phương của sân bay đi; sân bay thiếu múi giờ thì coi là giờ Việt Nam.
  private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private FlightInstanceTimes() {
  }

  /** Thời điểm khởi hành tuyệt đối; null khi không có suất bay hoặc giờ khởi hành. */
  public static Instant departureInstant(final FlightInstanceResponse flight) {
    if (flight == null || flight.getDepartureDateTime() == null) {
      return null;
    }
    final ZoneId zone = flight.getDepartureAirport() != null && flight.getDepartureAirport().getTimeZone() != null
        ? flight.getDepartureAirport().getTimeZone() : DEFAULT_ZONE;
    return flight.getDepartureDateTime().atZone(zone).toInstant();
  }
}
