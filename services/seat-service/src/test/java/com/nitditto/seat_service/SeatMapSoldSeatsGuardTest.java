package com.nitditto.seat_service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.config.SeatPricingProperties;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.CabinClass;
import com.nitditto.model.SeatMap;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.CabinClassRepository;
import com.nitditto.repository.SeatInstanceRepository;
import com.nitditto.repository.SeatMapRepository;
import com.nitditto.repository.SeatRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.SeatService;
import com.nitditto.service.impl.CabinClassServiceImpl;
import com.nitditto.service.impl.SeatMapServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Ghế đã bán hoặc đang giữ thì không được xoá sơ đồ ghế / hạng ghế: vé sẽ trỏ vào ghế không còn tồn tại. */
@ExtendWith(MockitoExtension.class)
class SeatMapSoldSeatsGuardTest {

  private static final Instant NOW = Instant.parse("2026-12-26T00:00:00Z");

  @Mock
  private SeatRepository seatRepository;
  @Mock
  private SeatMapRepository seatMapRepository;
  @Mock
  private CabinClassRepository cabinClassRepository;
  @Mock
  private SeatInstanceRepository seatInstanceRepository;
  @Mock
  private SeatService seatService;
  @Mock
  private AirlineClient airlineClient;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID airlineId = UUID.randomUUID();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private AirlineOwnershipGuard guard;

  @BeforeEach
  void setUp() {
    this.guard = new AirlineOwnershipGuard(this.airlineClient);
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(ApiResponse.success(
        AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
  }

  @Test
  void deleteSeatMap_withSoldSeats_isRejectedAndKeepsSeats() {
    final SeatMap map = SeatMap.builder().airlineId(this.airlineId).build();
    map.setId(UUID.randomUUID());
    when(this.seatMapRepository.findById(map.getId())).thenReturn(Optional.of(map));
    when(this.seatInstanceRepository.existsSoldOrHeldBySeatMapId(map.getId(), NOW)).thenReturn(true);
    final SeatMapServiceImpl service = new SeatMapServiceImpl(this.seatMapRepository, this.cabinClassRepository,
        this.seatRepository, this.seatService, this.guard, this.seatInstanceRepository,
        new SeatPricingProperties(0, 0), this.clock);

    assertThatThrownBy(() -> service.deleteSeatMap(this.ownerId, map.getId()))
        .isInstanceOf(BusinessException.class);
    verify(this.seatRepository, never()).deleteBySeatMapId(any());
    verify(this.seatMapRepository, never()).deleteById(any());
  }

  @Test
  void deleteCabinClass_withSoldSeats_isRejectedAndKeepsSeats() {
    final UUID aircraftId = UUID.randomUUID();
    final CabinClass cabin = CabinClass.builder().aircraftId(aircraftId).build();
    cabin.setId(UUID.randomUUID());
    when(this.cabinClassRepository.findById(cabin.getId())).thenReturn(Optional.of(cabin));
    when(this.airlineClient.getAircraftById(aircraftId)).thenReturn(ApiResponse.success(
        AircraftResponse.builder().id(aircraftId).airlineId(this.airlineId).build()));
    when(this.seatInstanceRepository.existsSoldOrHeldByCabinClassId(eq(cabin.getId()), eq(NOW))).thenReturn(true);
    final CabinClassServiceImpl service = new CabinClassServiceImpl(this.cabinClassRepository,
        this.seatMapRepository, this.seatRepository, this.guard, this.seatInstanceRepository, this.clock);

    assertThatThrownBy(() -> service.deleteCabinClass(this.ownerId, cabin.getId()))
        .isInstanceOf(BusinessException.class);
    verify(this.seatRepository, never()).deleteByCabinClassId(any());
    verify(this.cabinClassRepository, never()).deleteById(any());
  }
}
