package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nitditto.mapper.FlightScheduleMapper;
import com.nitditto.model.Flight;
import com.nitditto.model.FlightSchedule;
import com.nitditto.payload.request.FlightInstanceRequest;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlightScheduleMapperTest {

  // 2026-12-21 là thứ Hai.
  private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);

  private final Flight flight = flight();

  @Test
  void toInstanceRequests_onlyOperatingDays_inclusiveOfBothEnds() {
    final FlightSchedule schedule = schedule(LocalTime.of(8, 0), LocalTime.of(10, 0), DayOfWeek.MONDAY,
        DayOfWeek.WEDNESDAY);

    final List<FlightInstanceRequest> requests = FlightScheduleMapper.toInstanceRequests(schedule, this.flight,
        MONDAY, MONDAY.plusDays(6));

    assertThat(requests).extracting(FlightInstanceRequest::getDepartureDateTime)
        .containsExactly(LocalDateTime.of(MONDAY, LocalTime.of(8, 0)),
            LocalDateTime.of(MONDAY.plusDays(2), LocalTime.of(8, 0)));
  }

  @Test
  void toInstanceRequests_arrivalBeforeDeparture_landsNextDay() {
    final FlightSchedule schedule = schedule(LocalTime.of(22, 30), LocalTime.of(1, 15), DayOfWeek.MONDAY);

    final FlightInstanceRequest request = FlightScheduleMapper
        .toInstanceRequests(schedule, this.flight, MONDAY, MONDAY).get(0);

    assertThat(request.getArrivalDateTime()).isEqualTo(LocalDateTime.of(MONDAY.plusDays(1), LocalTime.of(1, 15)));
  }

  @Test
  void toInstanceRequests_copiesRouteAndScheduleIds() {
    final FlightSchedule schedule = schedule(LocalTime.of(8, 0), LocalTime.of(10, 0), DayOfWeek.MONDAY);

    final FlightInstanceRequest request = FlightScheduleMapper
        .toInstanceRequests(schedule, this.flight, MONDAY, MONDAY).get(0);

    assertThat(request.getScheduleId()).isEqualTo(schedule.getId());
    assertThat(request.getFlightId()).isEqualTo(this.flight.getId());
    assertThat(request.getDepartureAirportId()).isEqualTo(this.flight.getDepartureAirportId());
    assertThat(request.getArrivalAirportId()).isEqualTo(this.flight.getArrivalAirportId());
  }

  @Test
  void toInstanceRequests_emptyWhenRangeIsInverted() {
    final FlightSchedule schedule = schedule(LocalTime.of(8, 0), LocalTime.of(10, 0), DayOfWeek.MONDAY);

    assertThat(FlightScheduleMapper.toInstanceRequests(schedule, this.flight, MONDAY.plusDays(1), MONDAY)).isEmpty();
  }

  private static FlightSchedule schedule(final LocalTime departure, final LocalTime arrival,
      final DayOfWeek... days) {
    final FlightSchedule schedule = FlightSchedule.builder().departureTime(departure).arrivalTime(arrival)
        .operatingDays(Set.of(days)).build();
    schedule.setId(UUID.randomUUID());
    return schedule;
  }

  private static Flight flight() {
    final Flight flight = Flight.builder().airlineId(UUID.randomUUID()).aircraftId(UUID.randomUUID())
        .departureAirportId(UUID.randomUUID()).arrivalAirportId(UUID.randomUUID()).build();
    flight.setId(UUID.randomUUID());
    return flight;
  }
}
