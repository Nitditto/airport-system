package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.model.Booking;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingConfirmationService;
import com.nitditto.service.ExpiredBookingSweeper;
import com.nitditto.service.PaymentWindow;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExpiredBookingSweeperTest {

  private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

  private final BookingRepository bookingRepository = mock(BookingRepository.class);
  private final BookingConfirmationService confirmationService = mock(BookingConfirmationService.class);
  private final PaymentClient paymentClient = mock(PaymentClient.class);
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final ExpiredBookingSweeper sweeper = new ExpiredBookingSweeper(this.bookingRepository,
      this.confirmationService, this.paymentClient, new PaymentWindow(15, this.clock), this.clock, 50);

  @Test
  void expiresOverdueBookings_withOneBatchPaymentLookup_andKeepsGoingWhenOneFails() {
    final UUID unpaid = UUID.randomUUID();
    final UUID paid = UUID.randomUUID();
    final UUID broken = UUID.randomUUID();
    final UUID alsoUnpaid = UUID.randomUUID();
    final List<UUID> due = List.of(unpaid, paid, broken, alsoUnpaid);
    when(this.bookingRepository.findIdsByStatusCreatedBefore(eq(BookingStatus.PENDING),
        eq(NOW.minusSeconds(15 * 60)), any())).thenReturn(due);
    final PaymentDTO paidPayment = mock(PaymentDTO.class);
    when(this.paymentClient.getPaymentsByBookingIds(due)).thenReturn(ApiResponse.success(Map.of(paid, paidPayment)));
    when(this.confirmationService.expireIfStale(unpaid, null)).thenReturn(BookingStatus.EXPIRED);
    when(this.confirmationService.expireIfStale(paid, paidPayment)).thenReturn(BookingStatus.PENDING);
    when(this.confirmationService.expireIfStale(broken, null)).thenThrow(new RuntimeException("lock timeout"));
    when(this.confirmationService.expireIfStale(alsoUnpaid, null)).thenReturn(BookingStatus.EXPIRED);

    assertThat(this.sweeper.sweepOnce()).isEqualTo(2);
    verify(this.paymentClient, times(1)).getPaymentsByBookingIds(any());
    verify(this.confirmationService).expireIfStale(alsoUnpaid, null);
  }

  @Test
  void tripLeg_usesThePaymentOfTheLeadingLeg() {
    final UUID lead = UUID.randomUUID();
    final Booking leg = Booking.builder().paymentBookingId(lead).build();
    leg.setId(UUID.randomUUID());
    when(this.bookingRepository.findIdsByStatusCreatedBefore(any(), any(), any())).thenReturn(List.of(leg.getId()));
    when(this.bookingRepository.findAllById(List.of(leg.getId()))).thenReturn(List.of(leg));
    final PaymentDTO paidPayment = mock(PaymentDTO.class);
    when(this.paymentClient.getPaymentsByBookingIds(List.of(lead))).thenReturn(ApiResponse.success(Map.of(lead,
        paidPayment)));
    when(this.confirmationService.expireIfStale(leg.getId(), paidPayment)).thenReturn(BookingStatus.PENDING);

    assertThat(this.sweeper.sweepOnce()).isZero();
    verify(this.confirmationService).expireIfStale(leg.getId(), paidPayment);
  }

  @Test
  void nothingDue_doesNotCallPaymentService() {
    when(this.bookingRepository.findIdsByStatusCreatedBefore(any(), any(), any())).thenReturn(List.of());

    assertThat(this.sweeper.sweepOnce()).isZero();
    verify(this.paymentClient, never()).getPaymentsByBookingIds(any());
  }
}
