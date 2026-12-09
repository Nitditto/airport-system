package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.CancelledFlightInstance;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.CancelledFlightInstanceRepository;
import com.nitditto.service.BookingCancellationService;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.SeatReservationService;
import com.nitditto.service.impl.FlightCancellationServiceImpl;
import feign.FeignException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlightCancellationServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");

  private final CancelledFlightInstanceRepository cancelledRepository = mock(CancelledFlightInstanceRepository.class);
  private final BookingRepository bookingRepository = mock(BookingRepository.class);
  private final BookingRefundService refundService = mock(BookingRefundService.class);
  private final BookingCancellationService cancellationService = mock(BookingCancellationService.class);
  private final SeatReservationService seatService = mock(SeatReservationService.class);
  private final FlightCancellationServiceImpl service = new FlightCancellationServiceImpl(this.cancelledRepository,
      this.bookingRepository, this.refundService, this.cancellationService, this.seatService,
      Clock.fixed(NOW, ZoneOffset.UTC));

  private final UUID flightInstanceId = UUID.randomUUID();

  private Booking booking(final BookingStatus status) {
    final Booking booking = Booking.builder().userId(UUID.randomUUID()).bookingStatus(status)
        .seatInstanceIds(List.of(UUID.randomUUID())).build();
    booking.setId(UUID.randomUUID());
    return booking;
  }

  private void listOpen(final Booking... bookings) {
    final List<UUID> ids = java.util.Arrays.stream(bookings).map(Booking::getId).toList();
    when(this.bookingRepository.findIdsByFlightInstanceIdAndStatusIn(eq(this.flightInstanceId), any()))
        .thenReturn(ids);
    when(this.bookingRepository.findAllById(ids)).thenReturn(List.of(bookings));
    when(this.refundService.findPayments(any())).thenReturn(java.util.Map.of());
  }

  @Test
  void process_refundsPaidBookingInFull_cancelsUnpaidWithoutRefund_andMarksCompleted() {
    final Booking paid = booking(BookingStatus.CONFIRMED);
    final Booking unpaid = booking(BookingStatus.PENDING);
    listOpen(paid, unpaid);
    final BookingRefundService.Outcome fullRefund = new BookingRefundService.Outcome(1_000_000.0,
        RefundStatus.SUCCESS, "full");
    when(this.refundService.refundUnfulfillablePayment(eq(paid.getId()), any(), any())).thenReturn(fullRefund);

    assertThat(this.service.process(this.flightInstanceId)).isTrue();

    verify(this.cancellationService).markCancelled(paid.getId(), fullRefund);
    verify(this.seatService).freeQuietly(paid.getSeatInstanceIds());
    verify(this.refundService, never()).refundUnfulfillablePayment(eq(unpaid.getId()), any(), any());
    verify(this.cancellationService).markCancelled(eq(unpaid.getId()), any());
    verify(this.seatService).releaseQuietly(unpaid.getUserId(), unpaid.getSeatInstanceIds());
    verify(this.cancelledRepository).markCompleted(this.flightInstanceId, NOW);
  }

  @Test
  void process_whenRefundFails_leavesThatBookingOpen_keepsGoing_andIsNotMarkedCompleted() {
    final Booking broken = booking(BookingStatus.CONFIRMED);
    final Booking fine = booking(BookingStatus.CONFIRMED);
    listOpen(broken, fine);
    when(this.refundService.refundUnfulfillablePayment(eq(broken.getId()), any(), any()))
        .thenThrow(mock(FeignException.class));
    when(this.refundService.refundUnfulfillablePayment(eq(fine.getId()), any(), any()))
        .thenReturn(BookingRefundService.Outcome.notApplicable());

    assertThat(this.service.process(this.flightInstanceId)).isFalse();

    verify(this.cancellationService, never()).markCancelled(eq(broken.getId()), any());
    verify(this.cancellationService).markCancelled(eq(fine.getId()), any());
    verify(this.cancelledRepository, never()).markCompleted(any(), any());
    // Chuyến lỗi mãi được chạm updatedAt để rơi xuống cuối hàng của job quét.
    verify(this.cancelledRepository).touch(this.flightInstanceId, NOW);
  }

  @Test
  void process_loadsBookingsAndPaymentsInBatches_notPerBooking() {
    final Booking first = booking(BookingStatus.CONFIRMED);
    final Booking second = booking(BookingStatus.CONFIRMED);
    listOpen(first, second);
    when(this.refundService.refundUnfulfillablePayment(any(), any(), any()))
        .thenReturn(BookingRefundService.Outcome.notApplicable());

    this.service.process(this.flightInstanceId);

    verify(this.bookingRepository, never()).findById(any());
    verify(this.refundService, org.mockito.Mockito.times(1)).findPayments(any());
  }

  @Test
  void process_skipsBookingThatIsNoLongerOpen() {
    final Booking alreadyCancelled = booking(BookingStatus.CANCELLED);
    listOpen(alreadyCancelled);

    assertThat(this.service.process(this.flightInstanceId)).isTrue();

    verify(this.refundService, never()).refundUnfulfillablePayment(any(), any(), any());
    verify(this.cancellationService, never()).markCancelled(any(), any());
  }

  @Test
  void register_reopensAnAlreadyCompletedRecord() {
    final CancelledFlightInstance done = CancelledFlightInstance.builder().flightInstanceId(this.flightInstanceId)
        .completedAt(NOW.minusSeconds(60)).build();
    when(this.cancelledRepository.findByFlightInstanceId(this.flightInstanceId)).thenReturn(Optional.of(done));

    this.service.register(this.flightInstanceId);

    assertThat(done.getCompletedAt()).isNull();
    verify(this.cancelledRepository).save(done);
    verify(this.cancelledRepository).touch(this.flightInstanceId, NOW);
  }

  @Test
  void retryPending_onlyPicksRecordsIdleLongerThanTheGracePeriod_andCountsFinishedOnes() {
    final CancelledFlightInstance pending = CancelledFlightInstance.builder().flightInstanceId(this.flightInstanceId)
        .build();
    when(this.cancelledRepository.findByCompletedAtIsNullAndUpdatedAtBeforeOrderByUpdatedAt(
        eq(NOW.minusSeconds(120)), any())).thenReturn(List.of(pending));
    listOpen();

    assertThat(this.service.retryPending(20)).isEqualTo(1);
    verify(this.cancelledRepository).markCompleted(this.flightInstanceId, NOW);
  }
}
