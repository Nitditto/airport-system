package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.CabinClassType;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.BaggagePolicy;
import com.nitditto.model.Fare;
import com.nitditto.model.FareRules;
import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FareCopyResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.BaggagePolicyRepository;
import com.nitditto.repository.FareRepository;
import com.nitditto.repository.FareRuleRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.FareCopyServiceImpl;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FareCopyServiceImplTest {

  @Mock
  private FareRepository fareRepository;
  @Mock
  private FareRuleRepository fareRuleRepository;
  @Mock
  private BaggagePolicyRepository baggagePolicyRepository;
  @Mock
  private AirlineClient airlineClient;
  @Mock
  private FlightClient flightClient;
  @Mock
  private SeatClient seatClient;
  @Captor
  private ArgumentCaptor<List<Fare>> faresCaptor;
  @Captor
  private ArgumentCaptor<List<FareRules>> rulesCaptor;

  private FareCopyServiceImpl service;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID airlineId = UUID.randomUUID();
  private final UUID sourceId = UUID.randomUUID();
  private final UUID sameAircraftFlight = UUID.randomUUID();
  private final UUID noBusinessFlight = UUID.randomUUID();
  private final UUID aircraftA = UUID.randomUUID();
  private final UUID aircraftB = UUID.randomUUID();
  private final UUID economyA = UUID.randomUUID();
  private final UUID businessA = UUID.randomUUID();
  private final UUID economyB = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    final AirlineOwnershipGuard guard =
        new AirlineOwnershipGuard(this.airlineClient, this.flightClient, this.seatClient, this.fareRepository);
    this.service = new FareCopyServiceImpl(this.fareRepository, this.fareRuleRepository,
        this.baggagePolicyRepository, guard, this.flightClient, this.seatClient);
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
    when(this.flightClient.getFlightById(this.sourceId)).thenReturn(
        ApiResponse.success(this.flight(this.sourceId, this.airlineId, this.aircraftA)));
  }

  @Test
  void copyFares_matchesCabinByType_andSkipsMissingCabinsAndTakenNames() {
    final Fare economy = this.fare("Eco Saver", CabinClassType.ECONOMY, UUID.randomUUID());
    final Fare business = this.fare("Biz Flex", CabinClassType.BUSINESS, UUID.randomUUID());
    when(this.fareRepository.findByFlightId(this.sourceId)).thenReturn(List.of(economy, business));
    when(this.flightClient.getFlightsByIds(List.of(this.sameAircraftFlight, this.noBusinessFlight))).thenReturn(
        ApiResponse.success(Map.of(
            this.sameAircraftFlight, this.flight(this.sameAircraftFlight, this.airlineId, this.aircraftA),
            this.noBusinessFlight, this.flight(this.noBusinessFlight, this.airlineId, this.aircraftB))));
    when(this.seatClient.getBookableByAircraftIds(eq(CabinClassType.ECONOMY), anyList())).thenReturn(
        ApiResponse.success(Map.of(this.aircraftA, this.cabin(this.economyA), this.aircraftB, this.cabin(this.economyB))));
    when(this.seatClient.getBookableByAircraftIds(eq(CabinClassType.BUSINESS), anyList())).thenReturn(
        ApiResponse.success(Map.of(this.aircraftA, this.cabin(this.businessA))));
    // Chuyến cùng máy bay đã có giá phổ thông cùng tên: không tạo bản trùng.
    final Fare taken = this.fare("Eco Saver", CabinClassType.ECONOMY, this.economyA);
    taken.setFlightId(this.sameAircraftFlight);
    when(this.fareRepository.findByFlightIdIn(any())).thenReturn(List.of(taken));
    when(this.fareRepository.saveAll(any())).thenAnswer(invocation -> {
      final List<Fare> saved = invocation.getArgument(0);
      saved.forEach(fare -> fare.setId(UUID.randomUUID()));
      return saved;
    });
    final FareRules rules = FareRules.builder().fareId(business.getId()).ruleName("Flex").isRefundable(true).build();
    when(this.fareRuleRepository.findByFareIdIn(any())).thenReturn(List.of(rules));
    when(this.baggagePolicyRepository.findByFareIdIn(any())).thenReturn(List.<BaggagePolicy>of());

    final FareCopyResponse response = this.service.copyFares(this.ownerId, new FlightCopyRequest(this.sourceId,
        List.of(this.sameAircraftFlight, this.noBusinessFlight, this.sourceId)));

    assertThat(response).isEqualTo(new FareCopyResponse(2, 2));
    verify(this.fareRepository).saveAll(this.faresCaptor.capture());
    assertThat(this.faresCaptor.getValue())
        .extracting(Fare::getFlightId, Fare::getCabinClassId, Fare::getName, Fare::getBaseFare)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(this.sameAircraftFlight, this.businessA, "Biz Flex", 1_000_000.0),
            org.assertj.core.groups.Tuple.tuple(this.noBusinessFlight, this.economyB, "Eco Saver", 1_000_000.0));
    verify(this.fareRuleRepository).saveAll(this.rulesCaptor.capture());
    final Fare businessCopy = this.faresCaptor.getValue().stream()
        .filter(fare -> "Biz Flex".equals(fare.getName())).findFirst().orElseThrow();
    assertThat(this.rulesCaptor.getValue()).singleElement()
        .satisfies(rule -> assertThat(rule.getFareId()).isEqualTo(businessCopy.getId()));
  }

  @Test
  void copyFares_toAnotherAirlinesFlight_isNotFound_andSavesNothing() {
    when(this.fareRepository.findByFlightId(this.sourceId))
        .thenReturn(List.of(this.fare("Eco Saver", CabinClassType.ECONOMY, UUID.randomUUID())));
    final UUID foreign = UUID.randomUUID();
    when(this.flightClient.getFlightsByIds(List.of(foreign))).thenReturn(
        ApiResponse.success(Map.of(foreign, this.flight(foreign, UUID.randomUUID(), this.aircraftB))));

    assertThatThrownBy(() -> this.service.copyFares(this.ownerId, new FlightCopyRequest(this.sourceId, List.of(foreign))))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.fareRepository, never()).saveAll(any());
  }

  private Fare fare(final String name, final CabinClassType type, final UUID cabinClassId) {
    final Fare fare = Fare.builder().name(name).cabinClass(type).cabinClassId(cabinClassId)
        .flightId(this.sourceId).baseFare(1_000_000.0).build();
    fare.setId(UUID.randomUUID());
    return fare;
  }

  private FlightResponse flight(final UUID id, final UUID airline, final UUID aircraft) {
    return FlightResponse.builder().id(id).airline(AirlineResponse.builder().id(airline).build())
        .aircraft(AircraftResponse.builder().id(aircraft).build()).build();
  }

  private CabinClassResponse cabin(final UUID id) {
    return CabinClassResponse.builder().id(id).build();
  }
}
