package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.PaymentRefundSucceededEvent;
import com.nitditto.payload.event.PaymentTransactionFailedEvent;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.impl.PaymentNoticeServiceImpl;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentNoticeServiceImplTest {

  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private BookingOutboxRepository outboxRepository;
  @InjectMocks
  private PaymentNoticeServiceImpl service;

  private final UUID bookingId = UUID.randomUUID();

  private Booking booking(final BookingStatus status) {
    final Booking booking = new Booking();
    booking.setId(this.bookingId);
    booking.setBookingStatus(status);
    when(this.bookingRepository.findById(this.bookingId)).thenReturn(Optional.of(booking));
    return booking;
  }

  private PaymentTransactionFailedEvent failed() {
    return new PaymentTransactionFailedEvent(UUID.randomUUID(), Instant.now(), UUID.randomUUID(), this.bookingId,
        UUID.randomUUID(), 1_000_000d, null, "cancelled");
  }

  @Test
  void paymentFailed_onPendingBooking_queuesOneRow_andSkipsRedelivery() {
    this.booking(BookingStatus.PENDING);
    final PaymentTransactionFailedEvent event = this.failed();
    when(this.outboxRepository.existsByEventId(any())).thenReturn(false, true);
    when(this.outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    this.service.notifyPaymentFailed(event);
    this.service.notifyPaymentFailed(event);

    final ArgumentCaptor<BookingOutboxEvent> row = ArgumentCaptor.forClass(BookingOutboxEvent.class);
    verify(this.outboxRepository).save(row.capture());
    assertThat(row.getValue().getKind()).isEqualTo(BookingOutboxEvent.Kind.PAYMENT_FAILED);
    assertThat(row.getValue().getBookingStatus()).isEqualTo(BookingStatus.PENDING);
  }

  @Test
  void paymentFailed_onConfirmedBooking_queuesNothing() {
    this.booking(BookingStatus.CONFIRMED);

    this.service.notifyPaymentFailed(this.failed());

    verify(this.outboxRepository, never()).save(any());
  }

  @Test
  void refundSucceeded_afterACancelEmailThatSaidPending_queuesRefundEmail() {
    this.booking(BookingStatus.CANCELLED);
    when(this.outboxRepository.findFirstByBookingIdAndBookingStatusAndKindIsNullOrderByCreatedAtDesc(this.bookingId,
        BookingStatus.CANCELLED)).thenReturn(Optional.of(BookingOutboxEvent.builder()
            .refundStatus(RefundStatus.PENDING).build()));
    when(this.outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    this.service.notifyRefundSucceeded(new PaymentRefundSucceededEvent(UUID.randomUUID(), Instant.now(),
        UUID.randomUUID(), UUID.randomUUID(), this.bookingId, 950_000d));

    final ArgumentCaptor<BookingOutboxEvent> row = ArgumentCaptor.forClass(BookingOutboxEvent.class);
    verify(this.outboxRepository).save(row.capture());
    assertThat(row.getValue().getKind()).isEqualTo(BookingOutboxEvent.Kind.REFUND_SUCCEEDED);
    assertThat(row.getValue().getRefundAmount()).isEqualTo(950_000d);
    assertThat(row.getValue().getRefundStatus()).isEqualTo(RefundStatus.SUCCESS);
  }

  @Test
  void refundSucceeded_whenCancelEmailAlreadySaidRefunded_orBookingStillActive_queuesNothing() {
    this.booking(BookingStatus.CANCELLED);
    when(this.outboxRepository.findFirstByBookingIdAndBookingStatusAndKindIsNullOrderByCreatedAtDesc(this.bookingId,
        BookingStatus.CANCELLED)).thenReturn(Optional.of(BookingOutboxEvent.builder()
            .refundStatus(RefundStatus.SUCCESS).build()));
    final PaymentRefundSucceededEvent event = new PaymentRefundSucceededEvent(UUID.randomUUID(), Instant.now(),
        UUID.randomUUID(), UUID.randomUUID(), this.bookingId, 950_000d);
    this.service.notifyRefundSucceeded(event);

    this.booking(BookingStatus.CONFIRMED);
    this.service.notifyRefundSucceeded(event);

    verify(this.outboxRepository, never()).save(any());
  }
}
