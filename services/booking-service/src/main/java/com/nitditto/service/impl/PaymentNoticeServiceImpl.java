package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.event.PaymentRefundSucceededEvent;
import com.nitditto.payload.event.PaymentTransactionFailedEvent;
import com.nitditto.repository.BookingOutboxRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.PaymentNoticeService;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class PaymentNoticeServiceImpl implements PaymentNoticeService {

  private final BookingRepository bookingRepository;
  private final BookingOutboxRepository outboxRepository;

  @Override
  public void notifyPaymentFailed(final PaymentTransactionFailedEvent event) {
    final Booking booking = this.bookingRepository.findById(event.bookingId()).orElse(null);
    if (booking == null || booking.getBookingStatus() != BookingStatus.PENDING) {
      log.info("Skip payment failed email bookingId={} eventId={}: booking is not pending", event.bookingId(),
          event.eventId());
      return;
    }
    this.queue(outboxEventId(event.eventId()), BookingOutboxEvent.builder().bookingId(booking.getId())
        .bookingStatus(BookingStatus.PENDING).kind(BookingOutboxEvent.Kind.PAYMENT_FAILED));
  }

  @Override
  public void notifyRefundSucceeded(final PaymentRefundSucceededEvent event) {
    final Booking booking = this.bookingRepository.findById(event.bookingId()).orElse(null);
    if (booking == null || booking.getBookingStatus() != BookingStatus.CANCELLED) {
      log.info("Skip refund email bookingId={} eventId={}: booking is not cancelled", event.bookingId(),
          event.eventId());
      return;
    }
    // Hoàn xong ngay lúc huỷ thì email huỷ đã ghi "Đã hoàn ...": không gửi thêm email thứ hai cùng nội dung.
    final boolean toldInCancelEmail = this.outboxRepository
        .findFirstByBookingIdAndBookingStatusAndKindIsNullOrderByCreatedAtDesc(booking.getId(), BookingStatus.CANCELLED)
        .map(row -> row.getRefundStatus() == RefundStatus.SUCCESS).orElse(false);
    if (toldInCancelEmail) {
      log.info("Skip refund email bookingId={} eventId={}: cancel email already said refunded", event.bookingId(),
          event.eventId());
      return;
    }
    this.queue(outboxEventId(event.eventId()), BookingOutboxEvent.builder().bookingId(booking.getId())
        .bookingStatus(BookingStatus.CANCELLED).kind(BookingOutboxEvent.Kind.REFUND_SUCCEEDED)
        .refundAmount(event.amount()).refundStatus(RefundStatus.SUCCESS));
  }

  private void queue(final UUID eventId, final BookingOutboxEvent.BookingOutboxEventBuilder row) {
    if (this.outboxRepository.existsByEventId(eventId)) {
      return;
    }
    final BookingOutboxEvent saved = this.outboxRepository.save(
        row.eventId(eventId).status(BookingOutboxEvent.Status.PENDING).build());
    log.info("Queued {} email bookingId={} eventId={}", saved.getKind(), saved.getBookingId(), eventId);
  }

  // Id cố định theo event nguồn: Kafka giao lại cùng event thì không xếp email thứ hai.
  private static UUID outboxEventId(final UUID sourceEventId) {
    return UUID.nameUUIDFromBytes((sourceEventId + ":notice").getBytes(StandardCharsets.UTF_8));
  }
}
