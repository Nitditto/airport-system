package com.nitditto.event;

import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BookingReservationConsumer {

  private final NotificationService notificationService;

  @KafkaListener(topics = "${kafka.topics.booking-reservation-confirmed}", groupId = "${spring.application.name}")
  public void onConfirmed(final BookingReservationEvent event) {
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_CONFIRMED);
  }

  @KafkaListener(topics = "${kafka.topics.booking-reservation-cancelled}", groupId = "${spring.application.name}")
  public void onCancelled(final BookingReservationEvent event) {
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_CANCELLED);
  }

  @KafkaListener(topics = "${kafka.topics.booking-reservation-expired}", groupId = "${spring.application.name}")
  public void onExpired(final BookingReservationEvent event) {
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_EXPIRED);
  }

  @KafkaListener(topics = "${kafka.topics.booking-reservation-payment-failed}", groupId = "${spring.application.name}")
  public void onPaymentFailed(final BookingReservationEvent event) {
    this.notificationService.notifyBooking(event, NotificationType.PAYMENT_FAILED);
  }

  @KafkaListener(topics = "${kafka.topics.booking-reservation-refunded}", groupId = "${spring.application.name}")
  public void onRefunded(final BookingReservationEvent event) {
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_REFUNDED);
  }

  @KafkaListener(topics = "${kafka.topics.booking-reservation-rescheduled}", groupId = "${spring.application.name}")
  public void onRescheduled(final BookingReservationEvent event) {
    this.notificationService.notifyBooking(event, NotificationType.BOOKING_RESCHEDULED);
  }
}
