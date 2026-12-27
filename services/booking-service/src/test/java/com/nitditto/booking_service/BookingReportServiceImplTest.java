package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.response.AirlineReportRow;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.impl.BookingReportServiceImpl;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BookingReportServiceImplTest {

  private static final UUID VN = UUID.randomUUID();
  private static final UUID VJ = UUID.randomUUID();

  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private PaymentClient paymentClient;
  @Mock
  private AirlineClient airlineClient;

  private BookingReportServiceImpl service;

  @BeforeEach
  void setUp() {
    this.service = new BookingReportServiceImpl(this.bookingRepository, this.paymentClient, this.airlineClient,
        "Asia/Ho_Chi_Minh");
  }

  private static BookingRepository.AirlineStatus row(final UUID id, final UUID airlineId, final BookingStatus status) {
    return new BookingRepository.AirlineStatus() {
      @Override
      public UUID getId() {
        return id;
      }

      @Override
      public UUID getAirlineId() {
        return airlineId;
      }

      @Override
      public BookingStatus getBookingStatus() {
        return status;
      }

      @Override
      public UUID getPaymentBookingId() {
        return null;
      }

      @Override
      public Double getTotalAmount() {
        return null;
      }
    };
  }

  private static PaymentDTO payment(final double amount, final PaymentStatus status) {
    return PaymentDTO.builder().amount(amount).paymentStatus(status).build();
  }

  @Test
  void groupsByAirlineAndSumsCollectedMoney() {
    final UUID confirmed = UUID.randomUUID();
    final UUID refunded = UUID.randomUUID();
    final UUID failed = UUID.randomUUID();
    final LocalDate day = LocalDate.of(2026, 12, 1);
    // Ngày 1/12 giờ Việt Nam bắt đầu lúc 17:00 UTC ngày 30/11.
    when(this.bookingRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
        Instant.parse("2026-11-30T17:00:00Z"), Instant.parse("2026-12-01T17:00:00Z")))
        .thenReturn(List.of(row(confirmed, VN, BookingStatus.CONFIRMED), row(refunded, VN, BookingStatus.CANCELLED),
            row(failed, VJ, BookingStatus.CANCELLED), row(UUID.randomUUID(), VJ, BookingStatus.EXPIRED),
            row(UUID.randomUUID(), VJ, BookingStatus.PENDING)));
    when(this.paymentClient.getPaymentsByBookingIds(anyList())).thenReturn(ApiResponse.success(Map.of(
        confirmed, payment(1_000_000, PaymentStatus.SUCCESS), refunded, payment(500_000, PaymentStatus.REFUNDED),
        failed, payment(900_000, PaymentStatus.FAILED))));
    final AirlineResponse vn = new AirlineResponse();
    vn.setIataCode("VN");
    vn.setName("Vietnam Airlines");
    when(this.airlineClient.getAirlinesByIds(anyList())).thenReturn(ApiResponse.success(Map.of(VN, vn)));

    final List<AirlineReportRow> report = this.service.byAirline(day, day);

    assertThat(report).containsExactly(
        new AirlineReportRow(VN, "VN", "Vietnam Airlines", 2, 1, 1, 0, 0, 1_500_000),
        new AirlineReportRow(VJ, null, null, 3, 0, 1, 1, 1, 0));
  }

  @Test
  void fetchesPaymentsInBatchesOf200() {
    final List<BookingRepository.AirlineStatus> rows = new ArrayList<>();
    for (int i = 0; i < 450; i++) {
      rows.add(row(UUID.randomUUID(), VN, BookingStatus.CONFIRMED));
    }
    when(this.bookingRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
        any(), any())).thenReturn(rows);
    when(this.paymentClient.getPaymentsByBookingIds(anyList())).thenReturn(ApiResponse.success(new HashMap<>()));
    when(this.airlineClient.getAirlinesByIds(anyList())).thenThrow(new RuntimeException("down"));

    final List<AirlineReportRow> report = this.service.byAirline(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));

    verify(this.paymentClient, times(3)).getPaymentsByBookingIds(anyList());
    assertThat(report).singleElement().satisfies(r -> {
      assertThat(r.bookings()).isEqualTo(450);
      assertThat(r.airlineName()).isNull();
    });
  }

  @Test
  void rejectsReversedOrTooLongRange() {
    assertThatThrownBy(() -> this.service.byAirline(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1)))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.service.byAirline(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 3)))
        .isInstanceOf(BusinessException.class);
    verify(this.bookingRepository, never()).findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
        any(), any());
  }

  @Test
  void forOwner_readsOnlyTheOwnersAirline_andReturnsZerosWhenEmpty() {
    final UUID owner = UUID.randomUUID();
    final AirlineResponse vn = new AirlineResponse();
    vn.setId(VN);
    vn.setIataCode("VN");
    vn.setName("Vietnam Airlines");
    when(this.airlineClient.getAirlineByOwner(owner)).thenReturn(ApiResponse.success(vn));
    final LocalDate day = LocalDate.of(2026, 12, 1);
    when(this.bookingRepository.findByAirlineIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(VN,
        Instant.parse("2026-11-30T17:00:00Z"), Instant.parse("2026-12-01T17:00:00Z"))).thenReturn(List.of());

    assertThat(this.service.forOwner(owner, day, day))
        .isEqualTo(new AirlineReportRow(VN, "VN", "Vietnam Airlines", 0, 0, 0, 0, 0, 0));
  }

  @Test
  void forOwner_withoutAirline_isForbidden() {
    final UUID owner = UUID.randomUUID();
    when(this.airlineClient.getAirlineByOwner(owner)).thenReturn(ApiResponse.success(null));

    assertThatThrownBy(() -> this.service.forOwner(owner, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1)))
        .isInstanceOf(com.nitditto.exception.ForbiddenException.class);
  }
}
