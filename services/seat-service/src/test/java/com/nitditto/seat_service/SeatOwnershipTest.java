package com.nitditto.seat_service;

import com.nitditto.config.SeatPricingProperties;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.CabinClass;
import com.nitditto.model.Seat;
import com.nitditto.model.SeatMap;
import com.nitditto.payload.request.CabinClassRequest;
import com.nitditto.payload.request.SeatRequest;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.CabinClassRepository;
import com.nitditto.repository.SeatMapRepository;
import com.nitditto.repository.SeatRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.CabinClassServiceImpl;
import com.nitditto.service.impl.SeatServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Owner hãng A không được sửa/xoá ghế, seat map, hạng ghế của hãng B: trả 404 và không ghi gì. */
@ExtendWith(MockitoExtension.class)
class SeatOwnershipTest {

  @Mock
  private SeatRepository seatRepository;
  @Mock
  private SeatMapRepository seatMapRepository;
  @Mock
  private CabinClassRepository cabinClassRepository;
  @Mock
  private AirlineClient airlineClient;
  @Mock
  private com.nitditto.repository.SeatInstanceRepository seatInstanceRepository;

  private SeatServiceImpl seatService;
  private CabinClassServiceImpl cabinClassService;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID ownAirlineId = UUID.randomUUID();
  private final UUID foreignAirlineId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    final AirlineOwnershipGuard guard = new AirlineOwnershipGuard(this.airlineClient);
    this.seatService = new SeatServiceImpl(this.seatRepository, this.seatMapRepository,
        this.cabinClassRepository, guard, new SeatPricingProperties(0, 0));
    this.cabinClassService = new CabinClassServiceImpl(this.cabinClassRepository, this.seatMapRepository,
        this.seatRepository, guard, this.seatInstanceRepository, java.time.Clock.systemUTC());
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.ownAirlineId).status(AirlineStatus.ACTIVE).build()));
  }

  @Test
  void updateSeat_ofAnotherAirline_isNotFound() {
    final SeatMap foreignMap = SeatMap.builder().airlineId(this.foreignAirlineId).build();
    foreignMap.setId(UUID.randomUUID());
    final Seat seat = Seat.builder().seatMapId(foreignMap.getId()).build();
    seat.setId(UUID.randomUUID());
    when(this.seatRepository.findById(seat.getId())).thenReturn(Optional.of(seat));
    when(this.seatMapRepository.findById(foreignMap.getId())).thenReturn(Optional.of(foreignMap));

    assertThatThrownBy(() -> this.seatService.updateSeat(this.ownerId, seat.getId(), new SeatRequest()))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.seatRepository, never()).save(any());
  }

  @Test
  void generateSeats_onAnotherAirlinesSeatMap_isNotFound() {
    final SeatMap foreignMap = SeatMap.builder().airlineId(this.foreignAirlineId).build();
    foreignMap.setId(UUID.randomUUID());
    when(this.seatMapRepository.findById(foreignMap.getId())).thenReturn(Optional.of(foreignMap));

    assertThatThrownBy(() -> this.seatService.generateSeatsForOwner(this.ownerId, foreignMap.getId()))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.seatRepository, never()).saveAll(any());
  }

  @Test
  void createCabinClass_onAnotherAirlinesAircraft_isNotFound() {
    final UUID foreignAircraftId = UUID.randomUUID();
    when(this.airlineClient.getAircraftById(foreignAircraftId)).thenReturn(ApiResponse.success(
        AircraftResponse.builder().id(foreignAircraftId).airlineId(this.foreignAirlineId).build()));
    final CabinClassRequest request = CabinClassRequest.builder()
        .aircraftId(foreignAircraftId).code("Y").name("ECONOMY").build();

    assertThatThrownBy(() -> this.cabinClassService.createCabinClass(this.ownerId, request))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.cabinClassRepository, never()).save(any());
  }

  @Test
  void deleteCabinClass_ofAnotherAirline_isNotFound_andNothingDeleted() {
    final CabinClass foreign = CabinClass.builder().aircraftId(UUID.randomUUID()).build();
    foreign.setId(UUID.randomUUID());
    when(this.cabinClassRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));
    when(this.airlineClient.getAircraftById(foreign.getAircraftId())).thenReturn(ApiResponse.success(
        AircraftResponse.builder().id(foreign.getAircraftId()).airlineId(this.foreignAirlineId).build()));

    assertThatThrownBy(() -> this.cabinClassService.deleteCabinClass(this.ownerId, foreign.getId()))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.cabinClassRepository, never()).deleteById(any());
    verify(this.seatRepository, never()).deleteByCabinClassId(any());
  }
}
