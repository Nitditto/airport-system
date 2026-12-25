package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.FlightStatus;
import com.nitditto.payload.event.FlightInstanceCancelledEvent;
import com.nitditto.payload.event.FlightInstanceRescheduledEvent;
import com.nitditto.client.LocationClient;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Flight;
import com.nitditto.model.FlightInstance;
import com.nitditto.payload.request.FlightInstanceRequest;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.AirportResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.repository.FlightInstanceRepository;
import com.nitditto.repository.FlightRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.FlightInstanceServiceImpl;
import com.nitditto.service.integration.FlightInstanceAssembler;
import com.nitditto.service.integration.ReferenceDataLoader;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class FlightInstanceServiceImplTest {

  @Mock
  private FlightRepository flightRepository;
  @Mock
  private FlightInstanceRepository flightInstanceRepository;
  @Mock
  private AirlineClient airlineClient;
  @Mock
  private LocationClient locationClient;
  @Mock
  private ApplicationEventPublisher eventPublisher;
  private FlightInstanceServiceImpl service;

  @Captor
  private ArgumentCaptor<List<FlightInstance>> savedCaptor;

  private final UUID airlineId = UUID.randomUUID();
  private final UUID aircraftId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    lenient().when(this.airlineClient.getLockedAirlineIds()).thenReturn(ApiResponse.success(List.of()));
    // Loader thật bọc quanh client mock: test đếm đúng số lời gọi HTTP mà service gây ra.
    this.service = new FlightInstanceServiceImpl(this.flightRepository, this.flightInstanceRepository,
        this.airlineClient, this.locationClient,
        new FlightInstanceAssembler(new ReferenceDataLoader(this.airlineClient, this.locationClient)),
        this.eventPublisher, new AirlineOwnershipGuard(this.airlineClient),
        java.time.Clock.systemUTC());
  }

  @Test
  void createFlightInstances_usesOneAircraftLookupAndOneSaveAll_forManyInstances() {
    final Flight flight = flight(this.airlineId);
    final List<FlightInstanceRequest> requests = List.of(
        request(flight.getId()), request(flight.getId()), request(flight.getId()));
    when(this.flightRepository.findAllById(List.of(flight.getId()))).thenReturn(List.of(flight));
    when(this.airlineClient.getAircraftsByIds(List.of(this.aircraftId))).thenReturn(
        ApiResponse.success(Map.of(this.aircraftId, AircraftResponse.builder().totalSeats(180).build())));

    this.service.createFlightInstances(this.airlineId, requests);

    verify(this.flightInstanceRepository).saveAll(this.savedCaptor.capture());
    assertThat(this.savedCaptor.getValue()).hasSize(3)
        .allSatisfy(instance -> {
          assertThat(instance.getTotalSeats()).isEqualTo(180);
          assertThat(instance.getAvailableSeats()).isEqualTo(180);
        });
    verify(this.airlineClient).getAircraftsByIds(any());
    verify(this.flightInstanceRepository, never()).save(any());
  }

  @Test
  void createFlightInstances_onAircraftInMaintenance_isRejectedWithoutSaving() {
    final Flight flight = flight(this.airlineId);
    when(this.flightRepository.findAllById(List.of(flight.getId()))).thenReturn(List.of(flight));
    when(this.airlineClient.getAircraftsByIds(List.of(this.aircraftId))).thenReturn(ApiResponse.success(Map.of(
        this.aircraftId, AircraftResponse.builder().totalSeats(180)
            .status(com.nitditto.enums.AircraftStatus.MAINTENANCE).build())));

    assertThatThrownBy(() -> this.service.createFlightInstances(this.airlineId, List.of(request(flight.getId()))))
        .isInstanceOf(com.nitditto.exception.BusinessException.class);
    verify(this.flightInstanceRepository, never()).saveAll(any());
  }

  @Test
  void createFlightInstances_rejectsFlightOfAnotherAirline_withoutCallingAircraftOrSaving() {
    final Flight foreignFlight = flight(UUID.randomUUID());
    when(this.flightRepository.findAllById(List.of(foreignFlight.getId())))
        .thenReturn(List.of(foreignFlight));

    assertThatThrownBy(() -> this.service.createFlightInstances(
        this.airlineId, List.of(request(foreignFlight.getId()))))
        .isInstanceOf(ResourceNotFoundException.class);

    verifyNoInteractions(this.airlineClient);
    verify(this.flightInstanceRepository, never()).saveAll(any());
  }

  @Test
  void createFlightInstances_rejectsUnknownFlight() {
    final UUID unknownFlightId = UUID.randomUUID();
    when(this.flightRepository.findAllById(List.of(unknownFlightId))).thenReturn(List.of());

    assertThatThrownBy(() -> this.service.createFlightInstances(
        this.airlineId, List.of(request(unknownFlightId))))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void createFlightInstances_doesNothing_whenThereAreNoRequests() {
    this.service.createFlightInstances(this.airlineId, List.of());

    verifyNoInteractions(this.flightRepository, this.airlineClient, this.flightInstanceRepository);
  }

  @Test
  void searchPublic_usesFixedNumberOfLookups_regardlessOfInstanceCount() {
    final UUID departureId = UUID.randomUUID();
    final UUID arrivalId = UUID.randomUUID();
    final Flight flight = flight(this.airlineId);
    final List<FlightInstance> instances = List.of(
        instance(flight, departureId, arrivalId), instance(flight, departureId, arrivalId),
        instance(flight, departureId, arrivalId));
    when(this.flightInstanceRepository.searchOpenForSale(any(), any(), any(), any(), any(), anyInt(), any(), any()))
        .thenReturn(new PageImpl<>(instances));
    when(this.flightRepository.findAllById(any())).thenReturn(List.of(flight));
    when(this.airlineClient.getAirlinesByIds(any())).thenReturn(ApiResponse.success(
        Map.of(this.airlineId, AirlineResponse.builder().name("SkyAir").build())));
    when(this.airlineClient.getAircraftsByIds(any())).thenReturn(ApiResponse.success(
        Map.of(this.aircraftId, AircraftResponse.builder().model("A320").build())));
    when(this.locationClient.getAirportById(any())).thenReturn(
        ApiResponse.success(AirportResponse.builder().build()));
    when(this.locationClient.getAirportsByIds(any())).thenReturn(ApiResponse.success(Map.of(
        departureId, AirportResponse.builder().id(departureId).build(),
        arrivalId, AirportResponse.builder().id(arrivalId).build())));

    final Page<FlightInstanceResponse> result = this.service.searchPublic(
        departureId, arrivalId, LocalDate.now().plusDays(1), 2, PageRequest.of(0, 50));

    assertThat(result.getContent()).hasSize(3)
        .allSatisfy(r -> {
          assertThat(r.getAirlineName()).isEqualTo("SkyAir");
          assertThat(r.getAircraftId()).isEqualTo(this.aircraftId);
        });
    verify(this.airlineClient, times(1)).getAirlinesByIds(any());
    verify(this.airlineClient, times(1)).getAircraftsByIds(any());
    // 1 lần tra múi giờ sân bay đi + 1 lần batch cho mọi sân bay hiển thị
    verify(this.locationClient, times(1)).getAirportById(departureId);
    verify(this.locationClient, times(1)).getAirportsByIds(any());
    verify(this.airlineClient, never()).getAirlineByOwner(any());
  }

  @Test
  void getByAirlineId_usesFixedNumberOfRemoteCalls_regardlessOfInstanceCount() {
    final UUID ownerId = UUID.randomUUID();
    final UUID departureId = UUID.randomUUID();
    final UUID arrivalId = UUID.randomUUID();
    final Flight flight = flight(this.airlineId);
    final List<FlightInstance> instances = List.of(
        withId(instance(flight, departureId, arrivalId)), withId(instance(flight, departureId, arrivalId)),
        withId(instance(flight, departureId, arrivalId)));
    when(this.airlineClient.getAirlineByOwner(ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
    when(this.flightInstanceRepository.findByAirlineId(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(new PageImpl<>(instances));
    when(this.flightRepository.findAllById(any())).thenReturn(List.of(flight));
    when(this.airlineClient.getAirlinesByIds(any())).thenReturn(ApiResponse.success(
        Map.of(this.airlineId, AirlineResponse.builder().name("SkyAir").build())));
    when(this.airlineClient.getAircraftsByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    when(this.locationClient.getAirportsByIds(any())).thenReturn(ApiResponse.success(Map.of()));

    final Page<FlightInstanceResponse> result = this.service.getByAirlineId(
        ownerId, null, null, null, null, PageRequest.of(0, 20));

    assertThat(result.getContent()).hasSize(3)
        .allSatisfy(r -> assertThat(r.getAirlineName()).isEqualTo("SkyAir"));
    verify(this.airlineClient, times(1)).getAirlinesByIds(any());
    verify(this.airlineClient, times(1)).getAircraftsByIds(any());
    verify(this.locationClient, times(1)).getAirportsByIds(List.of(departureId, arrivalId));
    verify(this.airlineClient, never()).getAirlineById(any());
    verify(this.locationClient, never()).getAirportById(any());
  }

  @Test
  void searchPublic_returnsEmptyWithoutCallingOtherServices_whenNothingMatches() {
    when(this.flightInstanceRepository.searchOpenForSale(any(), any(), any(), any(), any(), anyInt(), any(), any()))
        .thenReturn(Page.empty());
    when(this.locationClient.getAirportById(any())).thenReturn(
        ApiResponse.success(AirportResponse.builder().build()));

    final Page<FlightInstanceResponse> result = this.service.searchPublic(
        UUID.randomUUID(), UUID.randomUUID(), LocalDate.now(), 1, PageRequest.of(0, 50));

    assertThat(result.getContent()).isEmpty();
    verify(this.airlineClient, never()).getAirlinesByIds(any());
    verify(this.airlineClient, never()).getAircraftsByIds(any());
  }

  @Test
  void searchPublic_excludesLockedAirlines_andNeverPassesAnEmptyList() {
    final UUID locked = UUID.randomUUID();
    when(this.airlineClient.getLockedAirlineIds()).thenReturn(ApiResponse.success(List.of(locked)));
    when(this.locationClient.getAirportById(any())).thenReturn(
        ApiResponse.success(AirportResponse.builder().build()));
    when(this.flightInstanceRepository.searchOpenForSale(any(), any(), any(), any(), any(), anyInt(), any(), any()))
        .thenReturn(Page.empty());

    this.service.searchPublic(UUID.randomUUID(), UUID.randomUUID(), LocalDate.now(), 1, PageRequest.of(0, 50));

    @SuppressWarnings("unchecked")
    final ArgumentCaptor<java.util.Collection<UUID>> excluded = ArgumentCaptor.forClass(java.util.Collection.class);
    verify(this.flightInstanceRepository).searchOpenForSale(any(), any(), any(), any(), any(), anyInt(),
        excluded.capture(), any());
    assertThat(excluded.getValue()).contains(locked).hasSize(2);
  }

  @Test
  void searchPublic_comparesDepartureWithNowInTheDepartureAirportTimeZone() {
    final ZoneId farAhead = ZoneId.of("Pacific/Kiritimati"); // UTC+14, lệch xa mọi múi giờ server
    when(this.locationClient.getAirportById(any())).thenReturn(
        ApiResponse.success(AirportResponse.builder().timeZone(farAhead).build()));
    when(this.flightInstanceRepository.searchOpenForSale(any(), any(), any(), any(), any(), anyInt(), any(), any()))
        .thenReturn(Page.empty());

    this.service.searchPublic(UUID.randomUUID(), UUID.randomUUID(), LocalDate.now(), 1, PageRequest.of(0, 50));

    final ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
    verify(this.flightInstanceRepository).searchOpenForSale(any(), any(), any(), any(), now.capture(),
        anyInt(), any(), any());
    assertThat(now.getValue()).isCloseTo(LocalDateTime.now(farAhead), within(1, ChronoUnit.MINUTES));
  }

  @Test
  void searchPublic_passesPassengerCount_andCapsPageSize() {
    when(this.locationClient.getAirportById(any())).thenReturn(
        ApiResponse.success(AirportResponse.builder().build()));
    when(this.flightInstanceRepository.searchOpenForSale(any(), any(), any(), any(), any(), anyInt(), any(), any()))
        .thenReturn(Page.empty());

    this.service.searchPublic(UUID.randomUUID(), UUID.randomUUID(), LocalDate.now(), 3,
        PageRequest.of(0, 100_000));

    final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(this.flightInstanceRepository).searchOpenForSale(any(), any(), any(), any(), any(), eq(3),
        any(), pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
  }

  private static final LocalDateTime DEPARTURE = LocalDateTime.of(2027, 1, 10, 8, 0);

  private FlightInstance instance(final Flight flight, final UUID departureId, final UUID arrivalId) {
    return FlightInstance.builder().flightId(flight.getId()).airlineId(this.airlineId)
        .departureAirportId(departureId).arrivalAirportId(arrivalId).build();
  }

  private static FlightInstance withId(final FlightInstance instance) {
    instance.setId(UUID.randomUUID());
    return instance;
  }

  private Flight flight(final UUID ownerAirlineId) {
    final Flight flight = Flight.builder().airlineId(ownerAirlineId).aircraftId(this.aircraftId).build();
    flight.setId(UUID.randomUUID());
    return flight;
  }

  private FlightInstanceRequest request(final UUID flightId) {
    return FlightInstanceRequest.builder().flightId(flightId).build();
  }

  @Test
  void deleteFlightInstance_ofAnotherAirline_isNotFound_andNothingDeleted() {
    final UUID ownerId = UUID.randomUUID();
    final UUID foreignId = UUID.randomUUID();
    when(this.airlineClient.getAirlineByOwner(ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
    when(this.flightInstanceRepository.findByAirlineIdAndId(this.airlineId, foreignId))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.deleteFlightInstance(ownerId, foreignId))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.flightInstanceRepository, never()).delete(any(FlightInstance.class));
  }

  private FlightInstance stubOwnedInstance(final UUID ownerId, final FlightInstance existing) {
    when(this.airlineClient.getAirlineByOwner(ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
    when(this.flightInstanceRepository.findByAirlineIdAndId(this.airlineId, existing.getId()))
        .thenReturn(Optional.of(existing));
    lenient().when(this.flightInstanceRepository.save(any(FlightInstance.class))).thenAnswer(call -> call.getArgument(0));
    // Phần dựng response không phải trọng tâm của các test này.
    lenient().when(this.airlineClient.getAirlinesByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    lenient().when(this.airlineClient.getAircraftsByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    lenient().when(this.locationClient.getAirportsByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    return existing;
  }

  @Test
  void syncBookedSeats_delegatesToAtomicUpdate_andToleratesUnknownInstance() {
    final UUID id = UUID.randomUUID();
    when(this.flightInstanceRepository.syncAvailableSeats(id, 12)).thenReturn(0);

    this.service.syncBookedSeats(id, 12);

    verify(this.flightInstanceRepository).syncAvailableSeats(id, 12);
    verify(this.flightInstanceRepository, never()).save(any());
  }

  @Test
  void updateFlightInstance_ignoresSeatCountsFromClient() {
    final UUID ownerId = UUID.randomUUID();
    final FlightInstance existing = this.stubOwnedInstance(ownerId,
        withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID())));
    existing.setTotalSeats(180);
    existing.setAvailableSeats(120);
    final FlightInstanceRequest request = FlightInstanceRequest.builder().flightId(existing.getFlightId())
        .totalSeats(999).availableSeats(999).build();

    this.service.updateFlightInstance(ownerId, existing.getId(), request);

    assertThat(existing.getTotalSeats()).isEqualTo(180);
    assertThat(existing.getAvailableSeats()).isEqualTo(120);
  }

  @Test
  void updateFlightInstance_toCancelled_publishesCancelledEvent_evenWhenAlreadyCancelled() {
    final UUID ownerId = UUID.randomUUID();
    final FlightInstance existing = this.stubOwnedInstance(ownerId,
        withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID())));
    existing.setStatus(FlightStatus.CANCELLED);
    final FlightInstanceRequest request = FlightInstanceRequest.builder().flightId(existing.getFlightId())
        .status(FlightStatus.CANCELLED).build();

    this.service.updateFlightInstance(ownerId, existing.getId(), request);

    final ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    verify(this.eventPublisher).publishEvent(event.capture());
    assertThat(event.getValue()).isInstanceOfSatisfying(FlightInstanceCancelledEvent.class,
        e -> assertThat(e.flightInstanceId()).isEqualTo(existing.getId()));
  }

  @Test
  void updateFlightInstance_toCancelled_isRejectedOnceTheFlightHasDeparted() {
    final UUID ownerId = UUID.randomUUID();
    final FlightInstance existing = this.stubOwnedInstance(ownerId,
        withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID())));
    existing.setStatus(FlightStatus.COMPLETED);
    final FlightInstanceRequest request = FlightInstanceRequest.builder().flightId(existing.getFlightId())
        .status(FlightStatus.CANCELLED).build();

    assertThatThrownBy(() -> this.service.updateFlightInstance(ownerId, existing.getId(), request))
        .isInstanceOf(BusinessException.class);

    verify(this.eventPublisher, never()).publishEvent(any(Object.class));
    assertThat(existing.getStatus()).isEqualTo(FlightStatus.COMPLETED);
  }

  private FlightInstance stubAnyInstance(final FlightStatus status) {
    final FlightInstance existing = withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID()));
    existing.setStatus(status);
    when(this.flightInstanceRepository.findById(existing.getId())).thenReturn(Optional.of(existing));
    lenient().when(this.flightInstanceRepository.save(any(FlightInstance.class))).thenAnswer(call -> call.getArgument(0));
    lenient().when(this.airlineClient.getAirlinesByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    lenient().when(this.airlineClient.getAircraftsByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    lenient().when(this.locationClient.getAirportsByIds(any())).thenReturn(ApiResponse.success(Map.of()));
    return existing;
  }

  @Test
  void adminCancel_flightOfAnyAirline_cancelsPublishesCancelledEventAndAudits() {
    final FlightInstance existing = this.stubAnyInstance(FlightStatus.SCHEDULED);

    this.service.cancelByAdmin(existing.getId(), "Thời tiết xấu", UUID.randomUUID());

    assertThat(existing.getStatus()).isEqualTo(FlightStatus.CANCELLED);
    final ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(this.eventPublisher, org.mockito.Mockito.times(2)).publishEvent(events.capture());
    assertThat(events.getAllValues().get(0)).isInstanceOfSatisfying(FlightInstanceCancelledEvent.class,
        e -> assertThat(e.flightInstanceId()).isEqualTo(existing.getId()));
    assertThat(events.getAllValues().get(1)).isInstanceOfSatisfying(com.nitditto.payload.event.AuditEvent.class, a -> {
      assertThat(a.action()).isEqualTo("FLIGHT_INSTANCE_CANCELLED_BY_ADMIN");
      assertThat(a.airlineId()).isEqualTo(this.airlineId);
      assertThat(a.detail()).containsEntry("previousStatus", "SCHEDULED").containsEntry("reason", "Thời tiết xấu");
    });
  }

  @Test
  void adminCancel_isRejectedOnceTheFlightHasDeparted() {
    final FlightInstance existing = this.stubAnyInstance(FlightStatus.DEPARTED);

    assertThatThrownBy(() -> this.service.cancelByAdmin(existing.getId(), "x", UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);

    verify(this.eventPublisher, never()).publishEvent(any(Object.class));
    assertThat(existing.getStatus()).isEqualTo(FlightStatus.DEPARTED);
  }

  @Test
  void updateFlightInstance_toDelayed_doesNotPublishCancelledEvent() {
    final UUID ownerId = UUID.randomUUID();
    final FlightInstance existing = this.stubOwnedInstance(ownerId,
        withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID())));
    existing.setStatus(FlightStatus.SCHEDULED);
    existing.setDepartureDateTime(DEPARTURE);
    final FlightInstanceRequest request = FlightInstanceRequest.builder().flightId(existing.getFlightId())
        .status(FlightStatus.DELAYED).departureDateTime(DEPARTURE.plusHours(2)).build();

    this.service.updateFlightInstance(ownerId, existing.getId(), request);

    assertThat(existing.getStatus()).isEqualTo(FlightStatus.DELAYED);
    verify(this.eventPublisher, never()).publishEvent(any(FlightInstanceCancelledEvent.class));
    final ArgumentCaptor<FlightInstanceRescheduledEvent> event =
        ArgumentCaptor.forClass(FlightInstanceRescheduledEvent.class);
    verify(this.eventPublisher).publishEvent(event.capture());
    assertThat(event.getValue().previousDepartureDateTime()).isEqualTo(DEPARTURE);
    assertThat(event.getValue().departureDateTime()).isEqualTo(DEPARTURE.plusHours(2));
  }

  @Test
  void updateFlightInstance_toDelayed_needsALaterDepartureTime() {
    final UUID ownerId = UUID.randomUUID();
    final FlightInstance existing = this.stubOwnedInstance(ownerId,
        withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID())));
    existing.setStatus(FlightStatus.SCHEDULED);
    existing.setDepartureDateTime(DEPARTURE);
    final FlightInstanceRequest request = FlightInstanceRequest.builder().flightId(existing.getFlightId())
        .status(FlightStatus.DELAYED).departureDateTime(DEPARTURE).build();

    assertThatThrownBy(() -> this.service.updateFlightInstance(ownerId, existing.getId(), request))
        .isInstanceOf(BusinessException.class).hasMessageContaining("later than the current one");
    assertThat(existing.getStatus()).isEqualTo(FlightStatus.SCHEDULED);
  }

  @Test
  void updateFlightInstance_followsTheStatusSteps_andRejectsGoingBack() {
    final UUID ownerId = UUID.randomUUID();
    final FlightInstance existing = this.stubOwnedInstance(ownerId,
        withId(instance(flight(this.airlineId), UUID.randomUUID(), UUID.randomUUID())));
    existing.setStatus(FlightStatus.BOARDING);

    this.service.updateFlightInstance(ownerId, existing.getId(), FlightInstanceRequest.builder()
        .flightId(existing.getFlightId()).status(FlightStatus.DEPARTED).build());
    assertThat(existing.getStatus()).isEqualTo(FlightStatus.DEPARTED);

    for (final FlightStatus target : List.of(FlightStatus.SCHEDULED, FlightStatus.BOARDING, FlightStatus.COMPLETED)) {
      assertThatThrownBy(() -> this.service.updateFlightInstance(ownerId, existing.getId(), FlightInstanceRequest
          .builder().flightId(existing.getFlightId()).status(target).build()))
          .isInstanceOf(BusinessException.class);
    }
    assertThat(existing.getStatus()).isEqualTo(FlightStatus.DEPARTED);
  }
}
