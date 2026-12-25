package com.nitditto.event;

import com.nitditto.payload.event.PaymentRefundSucceededEvent;
import com.nitditto.payload.event.PaymentTransactionFailedEvent;
import com.nitditto.payload.event.PaymentTransactionSucceededEvent;
import com.nitditto.enums.BookingStatus;
import com.nitditto.service.PaymentNoticeService;
import com.nitditto.service.PaymentSettlementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Xác nhận booking khi payment thành công. payment-service (PaymentOutcomePublisher) gửi event này rồi gọi thêm HTTP
 * confirm ngay sau commit; Kafka là đường bền vững (retry được khi booking-service down).
 *
 * <p>booking-service là bên DUY NHẤT chốt/nhả ghế (qua SeatReservationService). confirmPayment idempotent: khoá dòng
 * booking và kiểm tra CONFIRMED trước mọi lời gọi ra ngoài, nên nhận cả HTTP lẫn Kafka là an toàn.
 *
 * <p>Không bắt exception ở đây: để DefaultErrorHandler (KafkaConsumerConfig) retry lỗi tạm thời.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventConsumer {

  private final PaymentSettlementService paymentSettlementService;
  private final PaymentNoticeService paymentNoticeService;

  @KafkaListener(topics = "${kafka.topics.payment-transaction-succeeded}", groupId = "${spring.application.name}")
  public void handlePaymentSucceeded(final PaymentTransactionSucceededEvent event) {
    log.info("Received PaymentTransactionSucceededEvent eventId={} bookingId={} paymentId={}", event.eventId(),
        event.bookingId(), event.paymentId());
    final BookingStatus status = this.paymentSettlementService.settle(event.bookingId());
    log.info("Booking {} is {} after Kafka event {}", event.bookingId(), status, event.eventId());
  }

  @KafkaListener(topics = "${kafka.topics.payment-transaction-failed}", groupId = "${spring.application.name}")
  public void handlePaymentFailed(final PaymentTransactionFailedEvent event) {
    // Không huỷ booking: người dùng còn được thanh toán lại trong thời hạn; booking hết hạn sẽ do expireIfStale xử lý.
    log.warn("Received PaymentTransactionFailedEvent eventId={} bookingId={} paymentId={} reason={}", event.eventId(),
        event.bookingId(), event.paymentId(), event.failureReason());
    this.paymentNoticeService.notifyPaymentFailed(event);
  }

  @KafkaListener(topics = "${kafka.topics.payment-refund-succeeded}", groupId = "${spring.application.name}")
  public void handleRefundSucceeded(final PaymentRefundSucceededEvent event) {
    log.info("Received PaymentRefundSucceededEvent eventId={} bookingId={} refundId={}", event.eventId(),
        event.bookingId(), event.refundId());
    this.paymentNoticeService.notifyRefundSucceeded(event);
  }
}
