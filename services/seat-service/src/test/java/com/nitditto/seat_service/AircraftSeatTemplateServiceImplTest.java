package com.nitditto.seat_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.config.SeatPricingProperties;
import com.nitditto.enums.SeatType;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Seat;
import com.nitditto.payload.request.ApplySeatTemplateRequest;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.repository.CabinClassRepository;
import com.nitditto.repository.SeatMapRepository;
import com.nitditto.repository.SeatRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.AircraftSeatTemplateServiceImpl;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Áp mẫu: dựng cả hạng ghế, sơ đồ và ghế một lần; không đè lên máy bay đã có hạng ghế. */
@ExtendWith(MockitoExtension.class)
class AircraftSeatTemplateServiceImplTest {

  private static final UUID USER = UUID.randomUUID();
  private static final UUID AIRLINE = UUID.randomUUID();
  private static final UUID AIRCRAFT = UUID.randomUUID();

  @Mock private CabinClassRepository cabinClassRepository;
  @Mock private SeatMapRepository seatMapRepository;
  @Mock private SeatRepository seatRepository;
  @Mock private AirlineOwnershipGuard ownershipGuard;

  private AircraftSeatTemplateServiceImpl service;

  @BeforeEach
  void setUp() {
    this.service = new AircraftSeatTemplateServiceImpl(this.cabinClassRepository, this.seatMapRepository,
        this.seatRepository, this.ownershipGuard, new SeatPricingProperties(50_000, 20_000));
    org.mockito.Mockito.lenient().when(this.ownershipGuard.writableAirlineIdOf(USER)).thenReturn(AIRLINE);
  }

  @Test
  @SuppressWarnings("unchecked")
  void appliesA350WithTheCabinTotals() {
    final List<CabinClassResponse> result =
        this.service.applyTemplate(USER, new ApplySeatTemplateRequest(AIRCRAFT, "a350-900"));

    final ArgumentCaptor<List<Seat>> seats = ArgumentCaptor.forClass(List.class);
    verify(this.seatRepository).saveAll(seats.capture());
    assertThat(seats.getValue()).hasSize(305);
    // Mã ghế = số hàng + chữ cột, không trùng trong toàn máy bay (số hàng liên tục giữa các khoang).
    assertThat(new HashSet<>(seats.getValue().stream().map(Seat::getSeatNumber).toList())).hasSize(305);
    assertThat(seats.getValue().stream().map(Seat::getSeatNumber)).contains("1A", "8A", "10A", "16A", "41I");
    assertThat(seats.getValue().stream().map(Seat::getSeatNumber)).doesNotContain("8B", "13A", "28D");

    assertThat(result).extracting(CabinClassResponse::getName)
        .containsExactly("BUSINESS", "PREMIUM_ECONOMY", "ECONOMY");
    assertThat(result).extracting(r -> r.getSeatMap().getTotalSeats()).containsExactly(29, 45, 231);
    assertThat(result.get(0).getSeatMap().getLayout()).isEqualTo("1-2-1");
    assertThat(result.get(2).getSeatMap().getStartRow()).isEqualTo(16);
  }

  @Test
  @SuppressWarnings("unchecked")
  void marksSeatTypesAndExitRowFromTheLayout() {
    this.service.applyTemplate(USER, new ApplySeatTemplateRequest(AIRCRAFT, "A350-900"));

    final ArgumentCaptor<List<Seat>> seats = ArgumentCaptor.forClass(List.class);
    verify(this.seatRepository).saveAll(seats.capture());
    final Seat exitSeat = seats.getValue().stream().filter(s -> s.getSeatNumber().equals("28A")).findFirst().orElseThrow();
    final Seat businessB = seats.getValue().stream().filter(s -> s.getSeatNumber().equals("1B")).findFirst().orElseThrow();

    assertThat(exitSeat.getIsEmergencyExit()).isTrue();
    assertThat(exitSeat.getHasExtraLegroom()).isTrue();
    assertThat(exitSeat.getSeatType()).isEqualTo(SeatType.WINDOW);
    // 1-2-1: ghế B nằm sát lối đi, không có ghế giữa.
    assertThat(businessB.getSeatType()).isEqualTo(SeatType.AISLE);
  }

  @Test
  void refusesAnAircraftThatAlreadyHasCabins() {
    when(this.cabinClassRepository.existsByAircraftId(AIRCRAFT)).thenReturn(true);

    assertThatThrownBy(() -> this.service.applyTemplate(USER, new ApplySeatTemplateRequest(AIRCRAFT, "A321")))
        .isInstanceOf(BusinessException.class);
    verify(this.seatRepository, never()).saveAll(anyList());
  }

  @Test
  void unknownTemplateIsNotFound() {
    assertThatThrownBy(() -> this.service.applyTemplate(USER, new ApplySeatTemplateRequest(AIRCRAFT, "B747")))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.cabinClassRepository, never()).saveAll(anyList());
  }

  @Test
  void listsEveryTemplateWithItsTotal() {
    assertThat(this.service.getTemplates()).hasSize(9);
    assertThat(this.service.getTemplates().stream()
        .filter(t -> t.code().equals("A350-900")).findFirst().orElseThrow().totalSeats()).isEqualTo(305);
  }
}
