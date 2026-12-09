package com.nitditto;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Fare;
import com.nitditto.payload.request.FareRequest;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.BaggagePolicyRepository;
import com.nitditto.repository.FareRepository;
import com.nitditto.repository.FareRuleRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.FareServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Owner hãng A không được tạo/sửa/xoá giá vé trên chuyến của hãng B. */
@ExtendWith(MockitoExtension.class)
class PricingOwnershipTest {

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

  private FareServiceImpl fareService;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID ownAirlineId = UUID.randomUUID();
  private final UUID foreignFlightId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    final AirlineOwnershipGuard guard =
        new AirlineOwnershipGuard(this.airlineClient, this.flightClient, this.seatClient, this.fareRepository);
    this.fareService = new FareServiceImpl(this.fareRepository, this.fareRuleRepository,
        this.baggagePolicyRepository, guard);
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.ownAirlineId).status(AirlineStatus.ACTIVE).build()));
    lenient().when(this.flightClient.getFlightById(this.foreignFlightId)).thenReturn(ApiResponse.success(
        FlightResponse.builder().id(this.foreignFlightId)
            .airline(AirlineResponse.builder().id(UUID.randomUUID()).build()).build()));
  }

  @Test
  void createFare_onAnotherAirlinesFlight_isNotFound() {
    final FareRequest request = new FareRequest();
    request.setFlightId(this.foreignFlightId);

    assertThatThrownBy(() -> this.fareService.createFare(this.ownerId, request))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.fareRepository, never()).save(any());
  }

  @Test
  void deleteFare_ofAnotherAirlinesFlight_isNotFound_andChildrenKept() {
    final Fare foreign = Fare.builder().flightId(this.foreignFlightId).build();
    foreign.setId(UUID.randomUUID());
    when(this.fareRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

    assertThatThrownBy(() -> this.fareService.deleteFareById(this.ownerId, foreign.getId()))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.baggagePolicyRepository, never()).deleteByFareId(any());
    verify(this.fareRuleRepository, never()).deleteByFareId(any());
    verify(this.fareRepository, never()).deleteById(any());
  }

  @Test
  void createFare_withCabinClassOfAnotherAircraft_isNotFound() {
    final UUID ownFlightId = UUID.randomUUID();
    final UUID cabinClassId = UUID.randomUUID();
    when(this.flightClient.getFlightById(ownFlightId)).thenReturn(ApiResponse.success(
        FlightResponse.builder().id(ownFlightId)
            .airline(AirlineResponse.builder().id(this.ownAirlineId).build())
            .aircraft(AircraftResponse.builder().id(UUID.randomUUID()).build()).build()));
    when(this.seatClient.getCabinClassById(cabinClassId)).thenReturn(ApiResponse.success(
        CabinClassResponse.builder().id(cabinClassId).aircraftId(UUID.randomUUID()).build()));
    final FareRequest request = new FareRequest();
    request.setFlightId(ownFlightId);
    request.setCabinClassId(cabinClassId);

    assertThatThrownBy(() -> this.fareService.createFare(this.ownerId, request))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.fareRepository, never()).save(any());
  }
}
