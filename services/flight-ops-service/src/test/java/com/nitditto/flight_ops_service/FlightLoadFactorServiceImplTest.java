package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.response.AirlineLoadFactorRow;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.FlightInstanceRepository;
import com.nitditto.service.impl.FlightLoadFactorServiceImpl;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FlightLoadFactorServiceImplTest {

  private static final UUID VN = UUID.randomUUID();
  private static final UUID VJ = UUID.randomUUID();

  @Mock
  private FlightInstanceRepository flightInstanceRepository;
  @Mock
  private AirlineClient airlineClient;
  @InjectMocks
  private FlightLoadFactorServiceImpl service;

  private static FlightInstanceRepository.AirlineSeats sum(final UUID airlineId, final long flights, final long seats,
      final long sold) {
    return new FlightInstanceRepository.AirlineSeats() {
      @Override
      public UUID getAirlineId() {
        return airlineId;
      }

      @Override
      public long getFlights() {
        return flights;
      }

      @Override
      public long getSeats() {
        return seats;
      }

      @Override
      public long getSold() {
        return sold;
      }
    };
  }

  @Test
  void addsAirlineNamesAndSortsBySeats() {
    when(this.flightInstanceRepository.sumSeatsByAirline(LocalDateTime.of(2026, 12, 1, 0, 0),
        LocalDateTime.of(2026, 12, 8, 0, 0))).thenReturn(List.of(sum(VJ, 2, 360, 90), sum(VN, 4, 720, 600)));
    final AirlineResponse vn = new AirlineResponse();
    vn.setIataCode("VN");
    vn.setName("Vietnam Airlines");
    when(this.airlineClient.getAirlinesByIds(anyList())).thenReturn(ApiResponse.success(Map.of(VN, vn)));

    final List<AirlineLoadFactorRow> rows = this.service.byAirline(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));

    assertThat(rows).containsExactly(new AirlineLoadFactorRow(VN, "VN", "Vietnam Airlines", 4, 720, 600),
        new AirlineLoadFactorRow(VJ, null, null, 2, 360, 90));
  }

  @Test
  void keepsNumbersWhenAirlineServiceFails() {
    when(this.flightInstanceRepository.sumSeatsByAirline(any(), any())).thenReturn(List.of(sum(VN, 1, 180, 10)));
    when(this.airlineClient.getAirlinesByIds(anyList())).thenThrow(new RuntimeException("down"));

    assertThat(this.service.byAirline(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1)))
        .containsExactly(new AirlineLoadFactorRow(VN, null, null, 1, 180, 10));
  }

  @Test
  void rejectsReversedOrTooLongRange() {
    assertThatThrownBy(() -> this.service.byAirline(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1)))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.service.byAirline(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 3)))
        .isInstanceOf(BusinessException.class);
    verify(this.flightInstanceRepository, never()).sumSeatsByAirline(any(), any());
  }

  @Test
  void forOwner_sumsOnlyTheOwnersAirline_andReturnsZerosWithoutFlights() {
    final UUID owner = UUID.randomUUID();
    final AirlineResponse vn = new AirlineResponse();
    vn.setId(VN);
    vn.setIataCode("VN");
    vn.setName("Vietnam Airlines");
    when(this.airlineClient.getAirlineByOwner(owner)).thenReturn(ApiResponse.success(vn));
    final LocalDateTime from = LocalDateTime.of(2026, 12, 1, 0, 0);
    final LocalDateTime to = LocalDateTime.of(2026, 12, 8, 0, 0);
    when(this.flightInstanceRepository.sumSeatsOfAirline(VN, from, to)).thenReturn(sum(VN, 4, 720, 600), (FlightInstanceRepository.AirlineSeats) null);

    assertThat(this.service.forOwner(owner, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7)))
        .isEqualTo(new AirlineLoadFactorRow(VN, "VN", "Vietnam Airlines", 4, 720, 600));
    assertThat(this.service.forOwner(owner, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7)))
        .isEqualTo(new AirlineLoadFactorRow(VN, "VN", "Vietnam Airlines", 0, 0, 0));
  }
}
