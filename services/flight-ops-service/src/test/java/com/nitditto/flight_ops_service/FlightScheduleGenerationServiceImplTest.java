package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.enums.FlightStatus;
import com.nitditto.model.Flight;
import com.nitditto.model.FlightInstance;
import com.nitditto.model.FlightSchedule;
import com.nitditto.payload.request.FlightInstanceRequest;
import com.nitditto.payload.response.FlightScheduleGenerationResponse;
import com.nitditto.repository.FlightInstanceRepository;
import com.nitditto.repository.FlightRepository;
import com.nitditto.repository.FlightScheduleRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FlightInstanceService;
import com.nitditto.service.impl.FlightScheduleGenerationServiceImpl;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FlightScheduleGenerationServiceImplTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);
  private static final int HORIZON_DAYS = 10;
  private static final int MAX_PER_SCHEDULE = 200;

  @Mock
  private FlightScheduleRepository flightScheduleRepository;
  @Mock
  private FlightRepository flightRepository;
  @Mock
  private FlightInstanceRepository flightInstanceRepository;
  @Mock
  private FlightInstanceService flightInstanceService;
  @Mock
  private AirlineOwnershipGuard ownershipGuard;

  @Captor
  private ArgumentCaptor<List<FlightInstanceRequest>> requestsCaptor;

  private FlightScheduleGenerationServiceImpl service;
  private final UUID airlineId = UUID.randomUUID();
  private final Flight flight = flight(this.airlineId);

  @BeforeEach
  void setUp() {
    final Clock clock = Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneOffset.UTC);
    this.service = new FlightScheduleGenerationServiceImpl(this.flightScheduleRepository, this.flightRepository,
        this.flightInstanceRepository, this.flightInstanceService, this.ownershipGuard, clock, HORIZON_DAYS,
        MAX_PER_SCHEDULE);
  }

  @Test
  void generateAhead_clipsToHorizon_skipsExistingDepartures_andRecordsGeneratedUntil() {
    final FlightSchedule schedule = dailySchedule(TODAY.minusDays(20), TODAY.plusDays(90));
    final LocalDateTime alreadyThere = LocalDateTime.of(TODAY.plusDays(3), LocalTime.of(8, 0));
    when(this.flightInstanceRepository.findDepartureDateTimes(eq(schedule.getId()), any(), any()))
        .thenReturn(List.of(alreadyThere));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight);

    verify(this.flightInstanceService).createFlightInstances(eq(this.airlineId), this.requestsCaptor.capture());
    // Hôm nay + 10 ngày = 11 ngày (cả hai đầu), trừ 1 suất đã có.
    assertThat(this.requestsCaptor.getValue()).hasSize(10)
        .extracting(FlightInstanceRequest::getDepartureDateTime)
        .doesNotContain(alreadyThere)
        .allMatch(departure -> !departure.toLocalDate().isBefore(TODAY)
            && !departure.toLocalDate().isAfter(TODAY.plusDays(HORIZON_DAYS)));
    assertThat(result).isEqualTo(new FlightScheduleGenerationResponse(10, TODAY.plusDays(HORIZON_DAYS), false));
    verify(this.flightScheduleRepository).updateGeneratedUntil(schedule.getId(), TODAY.plusDays(HORIZON_DAYS));
  }

  @Test
  void generateAhead_whenOverTheCap_createsTheEarliestOnesAndReportsHasMore() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(90));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight, 3);

    verify(this.flightInstanceService).createFlightInstances(eq(this.airlineId), this.requestsCaptor.capture());
    assertThat(this.requestsCaptor.getValue()).extracting(r -> r.getDepartureDateTime().toLocalDate())
        .containsExactly(TODAY, TODAY.plusDays(1), TODAY.plusDays(2));
    // generatedUntil dừng ở ngày cuối đã tạo, không nhảy tới horizon: lần sau còn biết phải sinh tiếp.
    assertThat(result).isEqualTo(new FlightScheduleGenerationResponse(3, TODAY.plusDays(2), true));
    verify(this.flightScheduleRepository).updateGeneratedUntil(schedule.getId(), TODAY.plusDays(2));
  }

  @Test
  void generateAhead_withZeroBudget_createsNothingAndKeepsGeneratedUntil() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(90));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight, 0);

    assertThat(result).isEqualTo(new FlightScheduleGenerationResponse(0, null, true));
    verifyNoInteractions(this.flightInstanceService);
    verify(this.flightScheduleRepository, never()).updateGeneratedUntil(any(), any());
  }

  @Test
  void generateAhead_afterTheScheduleTimeChanged_doesNotCreateASecondInstanceOnTheSameDay() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(2));
    // Hai ngày đầu còn suất giờ cũ (07:00) trong khi lịch giờ là 08:00.
    when(this.flightInstanceRepository.findDepartureDateTimes(eq(schedule.getId()), any(), any()))
        .thenReturn(List.of(LocalDateTime.of(TODAY, LocalTime.of(7, 0)),
            LocalDateTime.of(TODAY.plusDays(1), LocalTime.of(7, 0))));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight);

    verify(this.flightInstanceService).createFlightInstances(eq(this.airlineId), this.requestsCaptor.capture());
    assertThat(this.requestsCaptor.getValue()).extracting(r -> r.getDepartureDateTime().toLocalDate())
        .containsExactly(TODAY.plusDays(2));
    assertThat(result.generated()).isEqualTo(1);
  }

  @Test
  void rescheduleUpcoming_movesUnsoldInstancesToTheNewTimes_keepingTheirDays() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(30));
    schedule.setDepartureTime(LocalTime.of(22, 30));
    schedule.setArrivalTime(LocalTime.of(0, 40));
    final FlightInstance first = instanceAt(schedule, TODAY.plusDays(1), LocalTime.of(8, 0));
    final FlightInstance second = instanceAt(schedule, TODAY.plusDays(2), LocalTime.of(8, 0));
    when(this.flightInstanceRepository.findUnsoldUpcomingBySchedule(eq(schedule.getId()), any()))
        .thenReturn(List.of(first, second));

    final int moved = this.service.rescheduleUpcoming(schedule);

    assertThat(moved).isEqualTo(2);
    assertThat(first.getDepartureDateTime()).isEqualTo(LocalDateTime.of(TODAY.plusDays(1), LocalTime.of(22, 30)));
    // Đi 22:30, đến 00:40: giờ đến rơi sang hôm sau.
    assertThat(first.getArrivalDateTime()).isEqualTo(LocalDateTime.of(TODAY.plusDays(2), LocalTime.of(0, 40)));
    assertThat(second.getDepartureDateTime().toLocalDate()).isEqualTo(TODAY.plusDays(2));
  }

  @Test
  void generateAhead_neverGoesPastEndDate() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(4));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight);

    assertThat(result.generated()).isEqualTo(5);
    assertThat(result.generatedUntil()).isEqualTo(TODAY.plusDays(4));
  }

  @Test
  void generateAhead_whenAlreadyGeneratedToTheHorizon_doesNothing() {
    final FlightSchedule schedule = dailySchedule(TODAY.minusDays(20), TODAY.plusDays(90));
    schedule.setGeneratedUntil(TODAY.plusDays(HORIZON_DAYS));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight);

    assertThat(result.generated()).isZero();
    verifyNoInteractions(this.flightInstanceRepository, this.flightInstanceService);
    verify(this.flightScheduleRepository, never()).updateGeneratedUntil(any(), any());
  }

  @Test
  void generateAhead_whenScheduleStartsBeyondTheHorizon_doesNothing() {
    final FlightSchedule schedule = dailySchedule(TODAY.plusDays(HORIZON_DAYS + 5), TODAY.plusDays(90));

    assertThat(this.service.generateAhead(schedule, this.flight).generated()).isZero();
    verifyNoInteractions(this.flightInstanceService);
  }

  @Test
  void generateAhead_whenEverythingExists_stillAdvancesGeneratedUntil() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(2));
    when(this.flightInstanceRepository.findDepartureDateTimes(eq(schedule.getId()), any(), any()))
        .thenReturn(List.of(LocalDateTime.of(TODAY, LocalTime.of(8, 0)),
            LocalDateTime.of(TODAY.plusDays(1), LocalTime.of(8, 0)),
            LocalDateTime.of(TODAY.plusDays(2), LocalTime.of(8, 0))));

    final FlightScheduleGenerationResponse result = this.service.generateAhead(schedule, this.flight);

    assertThat(result.generated()).isZero();
    verify(this.flightScheduleRepository).updateGeneratedUntil(schedule.getId(), TODAY.plusDays(2));
  }

  @Test
  void generateNow_inactiveSchedule_isRejected() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(30));
    schedule.setIsActive(false);
    ownerOf(schedule);

    assertThatThrownBy(() -> this.service.generateNow(UUID.randomUUID(), schedule.getId()))
        .isInstanceOf(BusinessException.class);
    verifyNoInteractions(this.flightInstanceService);
  }

  @Test
  void generateNow_scheduleOfAnotherAirline_isNotFound() {
    final FlightSchedule schedule = dailySchedule(TODAY, TODAY.plusDays(30));
    when(this.ownershipGuard.writableAirlineIdOf(any())).thenReturn(this.airlineId);
    when(this.flightScheduleRepository.findById(schedule.getId())).thenReturn(Optional.of(schedule));
    when(this.flightRepository.findByAirlineIdAndId(this.airlineId, schedule.getFlightId()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.generateNow(UUID.randomUUID(), schedule.getId()))
        .isInstanceOf(ResourceNotFoundException.class);
    verifyNoInteractions(this.flightInstanceService);
  }

  private void ownerOf(final FlightSchedule schedule) {
    when(this.ownershipGuard.writableAirlineIdOf(any())).thenReturn(this.airlineId);
    when(this.flightScheduleRepository.findById(schedule.getId())).thenReturn(Optional.of(schedule));
    when(this.flightRepository.findByAirlineIdAndId(this.airlineId, schedule.getFlightId()))
        .thenReturn(Optional.of(this.flight));
  }

  private FlightInstance instanceAt(final FlightSchedule schedule, final LocalDate day, final LocalTime time) {
    return FlightInstance.builder().scheduleId(schedule.getId()).flightId(schedule.getFlightId())
        .departureDateTime(LocalDateTime.of(day, time)).arrivalDateTime(LocalDateTime.of(day, time.plusHours(2)))
        .totalSeats(180).availableSeats(180).status(FlightStatus.SCHEDULED).build();
  }

  private FlightSchedule dailySchedule(final LocalDate start, final LocalDate end) {
    final FlightSchedule schedule = FlightSchedule.builder().flightId(this.flight.getId())
        .departureTime(LocalTime.of(8, 0)).arrivalTime(LocalTime.of(10, 0)).startDate(start).endDate(end)
        .operatingDays(EnumSet.allOf(DayOfWeek.class)).autoRenew(true).build();
    schedule.setId(UUID.randomUUID());
    return schedule;
  }

  private static Flight flight(final UUID airlineId) {
    final Flight flight = Flight.builder().airlineId(airlineId).aircraftId(UUID.randomUUID())
        .departureAirportId(UUID.randomUUID()).arrivalAirportId(UUID.randomUUID()).build();
    flight.setId(UUID.randomUUID());
    return flight;
  }
}
