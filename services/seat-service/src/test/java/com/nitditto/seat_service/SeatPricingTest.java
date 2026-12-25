package com.nitditto.seat_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.config.SeatPricingProperties;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.SeatType;
import com.nitditto.model.Seat;
import com.nitditto.model.SeatMap;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.CabinClassRepository;
import com.nitditto.repository.SeatInstanceRepository;
import com.nitditto.repository.SeatMapRepository;
import com.nitditto.repository.SeatRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.SeatService;
import com.nitditto.service.SeatSurchargeRule;
import com.nitditto.service.impl.SeatMapServiceImpl;
import com.nitditto.service.impl.SeatServiceImpl;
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

/** Phụ thu chọn ghế: tính theo quy tắc, ghi vào ghế mẫu lúc sinh, và áp lại cho suất đã sinh. */
@ExtendWith(MockitoExtension.class)
class SeatPricingTest {

  private static final SeatPricingProperties DEFAULTS = new SeatPricingProperties(50_000, 20_000);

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

  @Captor
  private ArgumentCaptor<List<Seat>> seatsCaptor;

  private AirlineOwnershipGuard guard;
  private final UUID ownerId = UUID.randomUUID();
  private final UUID airlineId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    this.guard = new AirlineOwnershipGuard(this.airlineClient);
  }

  @Test
  void frontRows_decreaseFromTheFirstRowAndStopAfterTheGroup() {
    final SeatMap map = seatMap(5, 150_000.0);

    // MIDDLE không có phụ thu theo loại nên chỉ còn phần hàng đầu.
    final double[] perRow = new double[6];
    for (int row = 1; row <= 6; row++) {
      perRow[row - 1] = SeatSurchargeRule.forNewSeat(map, SeatType.MIDDLE, row, DEFAULTS);
    }

    assertThat(perRow).containsExactly(150_000, 120_000, 90_000, 60_000, 30_000, 0);
  }

  @Test
  void withoutAnyRule_seatKeepsNullSoTheTypeDefaultsStillApplyWhenInstancesAreGenerated() {
    final SeatMap map = SeatMap.builder().totalRows(10).build();

    assertThat(SeatSurchargeRule.forNewSeat(map, SeatType.WINDOW, 1, DEFAULTS)).isNull();
  }

  @Test
  void typeSurcharge_usesTheMapValueWhenGiven_otherwiseTheConfiguredDefault() {
    final SeatMap defaults = seatMap(2, 100_000.0);
    final SeatMap overridden = seatMap(2, 100_000.0);
    overridden.setWindowSurcharge(80_000.0);

    // hàng 1 + cửa sổ: mặc định 50.000 hoặc giá riêng 80.000, cộng 100.000 của hàng đầu.
    assertThat(SeatSurchargeRule.forNewSeat(defaults, SeatType.WINDOW, 1, DEFAULTS)).isEqualTo(150_000.0);
    assertThat(SeatSurchargeRule.forNewSeat(overridden, SeatType.WINDOW, 1, DEFAULTS)).isEqualTo(180_000.0);
    // hàng 3 ngoài nhóm: chỉ còn phụ thu theo loại ghế.
    assertThat(SeatSurchargeRule.forNewSeat(defaults, SeatType.AISLE, 3, DEFAULTS)).isEqualTo(20_000.0);
  }

  @Test
  void generateSeats_writesTheRuleIntoEachTemplateSeat() {
    final SeatMap map = seatMap(1, 100_000.0);
    map.setTotalRows(2);
    map.setLeftSeatsPerRow(2);
    map.setRightSeatsPerRow(2);
    map.setId(UUID.randomUUID());
    map.setCabinClassId(UUID.randomUUID());
    when(this.seatRepository.existsBySeatMapId(map.getId())).thenReturn(false);
    when(this.seatMapRepository.findById(map.getId())).thenReturn(Optional.of(map));
    final SeatServiceImpl service = new SeatServiceImpl(this.seatRepository, this.seatMapRepository,
        this.cabinClassRepository, this.guard, DEFAULTS);

    service.generateSeats(map.getId());

    verify(this.seatRepository).saveAll(this.seatsCaptor.capture());
    final List<Seat> seats = this.seatsCaptor.getValue();
    assertThat(surchargeOf(seats, "1A")).isEqualTo(150_000.0); // cửa sổ hàng đầu
    assertThat(surchargeOf(seats, "1B")).isEqualTo(120_000.0); // lối đi hàng đầu
    assertThat(surchargeOf(seats, "2A")).isEqualTo(50_000.0); // cửa sổ ngoài nhóm hàng đầu
    assertThat(surchargeOf(seats, "2B")).isEqualTo(20_000.0);
  }

  @Test
  void applyPricing_updatesAvailableInstancesOncePerDistinctSurcharge() {
    final SeatMap map = seatMap(1, 100_000.0);
    map.setId(UUID.randomUUID());
    map.setAirlineId(this.airlineId);
    final Seat priced1 = seat(SeatType.WINDOW, 150_000.0);
    final Seat priced2 = seat(SeatType.AISLE, 150_000.0);
    final Seat unpricedWindow = seat(SeatType.WINDOW, null); // chưa có giá riêng: lấy mặc định theo loại ghế
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(ApiResponse.success(
        AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
    when(this.seatMapRepository.findById(map.getId())).thenReturn(Optional.of(map));
    when(this.seatRepository.findBySeatMapId(map.getId())).thenReturn(List.of(priced1, priced2, unpricedWindow));
    when(this.seatInstanceRepository.updateSurchargeOfAvailable(any(), eq(150_000.0))).thenReturn(40);
    when(this.seatInstanceRepository.updateSurchargeOfAvailable(any(), eq(50_000.0))).thenReturn(20);
    final SeatMapServiceImpl service = new SeatMapServiceImpl(this.seatMapRepository, this.cabinClassRepository,
        this.seatRepository, this.seatService, this.guard, this.seatInstanceRepository, DEFAULTS,
        java.time.Clock.systemUTC());

    final int updated = service.applyPricingToAvailableInstances(this.ownerId, map.getId());

    assertThat(updated).isEqualTo(60);
    verify(this.seatInstanceRepository).updateSurchargeOfAvailable(
        org.mockito.ArgumentMatchers.argThat(ids -> ids.size() == 2), eq(150_000.0));
    verify(this.seatInstanceRepository).updateSurchargeOfAvailable(
        org.mockito.ArgumentMatchers.argThat(ids -> ids.size() == 1), eq(50_000.0));
  }

  @Test
  void applyPricing_forAnotherAirlinesMap_changesNothing() {
    final SeatMap foreign = seatMap(1, 100_000.0);
    foreign.setId(UUID.randomUUID());
    foreign.setAirlineId(UUID.randomUUID());
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(ApiResponse.success(
        AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
    when(this.seatMapRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));
    final SeatMapServiceImpl service = new SeatMapServiceImpl(this.seatMapRepository, this.cabinClassRepository,
        this.seatRepository, this.seatService, this.guard, this.seatInstanceRepository, DEFAULTS,
        java.time.Clock.systemUTC());

    org.assertj.core.api.Assertions.assertThatThrownBy(
        () -> service.applyPricingToAvailableInstances(this.ownerId, foreign.getId()))
        .isInstanceOf(com.nitditto.exception.ResourceNotFoundException.class);
    verify(this.seatInstanceRepository, never()).updateSurchargeOfAvailable(any(), anyDouble());
  }

  private static SeatMap seatMap(final int frontRows, final double frontRowSurcharge) {
    return SeatMap.builder().totalRows(30).frontRows(frontRows).frontRowSurcharge(frontRowSurcharge).build();
  }

  private static Seat seat(final SeatType type, final Double surcharge) {
    final Seat seat = Seat.builder().seatType(type).premiumSuperCharge(surcharge).build();
    seat.setId(UUID.randomUUID());
    return seat;
  }

  private static Double surchargeOf(final List<Seat> seats, final String seatNumber) {
    return seats.stream().filter(seat -> seatNumber.equals(seat.getSeatNumber())).findFirst().orElseThrow()
        .getPremiumSuperCharge();
  }
}
