package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.model.Flight;
import com.nitditto.model.FlightSchedule;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightScheduleGenerationResponse;
import com.nitditto.repository.FlightRepository;
import com.nitditto.repository.FlightScheduleRepository;
import com.nitditto.service.FlightScheduleGenerationService;
import com.nitditto.service.impl.FlightScheduleRenewalServiceImpl;
import feign.FeignException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class FlightScheduleRenewalServiceImplTest {

  @Mock
  private FlightScheduleRepository flightScheduleRepository;
  @Mock
  private FlightRepository flightRepository;
  @Mock
  private AirlineClient airlineClient;
  @Mock
  private FlightScheduleGenerationService generationService;

  private static final int MAX_PER_AIRLINE = 5;

  private FlightScheduleRenewalServiceImpl service;

  @BeforeEach
  void setUp() {
    final Clock clock = Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneOffset.UTC);
    this.service = new FlightScheduleRenewalServiceImpl(this.flightScheduleRepository, this.flightRepository,
        this.airlineClient, this.generationService, clock, MAX_PER_AIRLINE);
  }

  @Test
  void renewAll_generatesOnlyForActiveAirlines_withOneBatchLookup() {
    final Flight activeFlight = flight(UUID.randomUUID());
    final Flight suspendedFlight = flight(UUID.randomUUID());
    final FlightSchedule activeSchedule = schedule(activeFlight);
    final FlightSchedule suspendedSchedule = schedule(suspendedFlight);
    stubPage(activeSchedule, suspendedSchedule);
    when(this.flightRepository.findAllById(any())).thenReturn(List.of(activeFlight, suspendedFlight));
    stubAirlines(Map.of(
        activeFlight.getAirlineId(), airline(activeFlight.getAirlineId(), AirlineStatus.ACTIVE),
        suspendedFlight.getAirlineId(), airline(suspendedFlight.getAirlineId(), AirlineStatus.SUSPENDED)));
    when(this.generationService.generateAhead(activeSchedule, activeFlight, MAX_PER_AIRLINE))
        .thenReturn(new FlightScheduleGenerationResponse(7, LocalDate.of(2027, 2, 19), false));

    final int generated = this.service.renewAll();

    assertThat(generated).isEqualTo(7);
    verify(this.generationService, never()).generateAhead(eq(suspendedSchedule), any(), anyInt());
    // Số lời gọi airline-core không phụ thuộc số lịch: một lô một lời gọi.
    verify(this.airlineClient, times(1)).getAirlinesByIds(any());
  }

  @Test
  void renewAll_sharesOneBudgetPerAirline_andDefersSchedulesOnceItIsSpent() {
    final UUID airlineId = UUID.randomUUID();
    final Flight flightA = flight(airlineId);
    final Flight flightB = flight(airlineId);
    final FlightSchedule first = schedule(flightA);
    final FlightSchedule second = schedule(flightB);
    stubPage(first, second);
    when(this.flightRepository.findAllById(any())).thenReturn(List.of(flightA, flightB));
    stubAirlines(Map.of(airlineId, airline(airlineId, AirlineStatus.ACTIVE)));
    when(this.generationService.generateAhead(first, flightA, MAX_PER_AIRLINE))
        .thenReturn(new FlightScheduleGenerationResponse(MAX_PER_AIRLINE, LocalDate.of(2026, 12, 25), true));

    assertThat(this.service.renewAll()).isEqualTo(MAX_PER_AIRLINE);
    // Lịch đầu đã dùng hết ngân sách của hãng: lịch sau để đêm mai, không gọi sinh.
    verify(this.generationService, never()).generateAhead(eq(second), any(), anyInt());
  }

  @Test
  void renewAll_oneFailingSchedule_doesNotStopTheOthers() {
    final Flight flightA = flight(UUID.randomUUID());
    final Flight flightB = flight(UUID.randomUUID());
    final FlightSchedule broken = schedule(flightA);
    final FlightSchedule healthy = schedule(flightB);
    stubPage(broken, healthy);
    when(this.flightRepository.findAllById(any())).thenReturn(List.of(flightA, flightB));
    stubAirlines(Map.of(
        flightA.getAirlineId(), airline(flightA.getAirlineId(), AirlineStatus.ACTIVE),
        flightB.getAirlineId(), airline(flightB.getAirlineId(), AirlineStatus.ACTIVE)));
    when(this.generationService.generateAhead(broken, flightA, MAX_PER_AIRLINE)).thenThrow(new IllegalStateException("aircraft gone"));
    when(this.generationService.generateAhead(healthy, flightB, MAX_PER_AIRLINE))
        .thenReturn(new FlightScheduleGenerationResponse(3, LocalDate.of(2027, 2, 19), false));

    assertThat(this.service.renewAll()).isEqualTo(3);
  }

  @Test
  void renewAll_whenAirlineCoreIsDown_skipsTheBatchWithoutGenerating() {
    final Flight flight = flight(UUID.randomUUID());
    stubPage(schedule(flight));
    when(this.flightRepository.findAllById(any())).thenReturn(List.of(flight));
    when(this.airlineClient.getAirlinesByIds(any())).thenThrow(FeignException.errorStatus("getAirlinesByIds",
        feign.Response.builder().status(503).reason("down")
            .request(feign.Request.create(feign.Request.HttpMethod.POST, "http://x", Map.of(), null, null, null))
            .build()));

    assertThat(this.service.renewAll()).isZero();
    verifyNoInteractions(this.generationService);
  }

  @Test
  void renewAll_withNoAutoRenewSchedules_makesNoRemoteCalls() {
    stubPage();

    assertThat(this.service.renewAll()).isZero();
    verifyNoInteractions(this.airlineClient, this.generationService);
  }

  private void stubPage(final FlightSchedule... schedules) {
    when(this.flightScheduleRepository.findByAutoRenewTrueAndIsActiveTrueAndEndDateGreaterThanEqual(
        eq(LocalDate.of(2026, 12, 21)), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(schedules)));
  }

  private void stubAirlines(final Map<UUID, AirlineResponse> airlines) {
    when(this.airlineClient.getAirlinesByIds(any())).thenReturn(ApiResponse.success(airlines));
  }

  private static AirlineResponse airline(final UUID id, final AirlineStatus status) {
    return AirlineResponse.builder().id(id).status(status).build();
  }

  private static Flight flight(final UUID airlineId) {
    final Flight flight = Flight.builder().airlineId(airlineId).aircraftId(UUID.randomUUID())
        .departureAirportId(UUID.randomUUID()).arrivalAirportId(UUID.randomUUID()).build();
    flight.setId(UUID.randomUUID());
    return flight;
  }

  private static FlightSchedule schedule(final Flight flight) {
    final FlightSchedule schedule = FlightSchedule.builder().flightId(flight.getId()).autoRenew(true).build();
    schedule.setId(UUID.randomUUID());
    return schedule;
  }
}
