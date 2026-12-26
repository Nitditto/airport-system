package com.nitditto.event;

import com.nitditto.payload.event.BookingLookupRequestedEvent;
import com.nitditto.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BookingLookupConsumer {

  private final NotificationService notificationService;

  @KafkaListener(topics = "${kafka.topics.booking-lookup-requested}", groupId = "${spring.application.name}")
  public void onBookingLookupRequested(final BookingLookupRequestedEvent event) {
    this.notificationService.notifyBookingLookup(event);
  }
}
