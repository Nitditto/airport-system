package com.nitditto.event;

import com.nitditto.payload.event.SeatInventoryChangedEvent;
import com.nitditto.service.FlightInstanceService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** Đồng bộ availableSeats theo số ghế đã bán của seat-service. Event mang giá trị tuyệt đối nên nhận trùng vẫn đúng. */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeatInventoryEventConsumer {

  private final FlightInstanceService flightInstanceService;

  @KafkaListener(topics = "${kafka.topics.seat-inventory-changed}", groupId = "${spring.application.name}")
  public void handleSeatInventoryChanged(final SeatInventoryChangedEvent event) {
    this.flightInstanceService.syncBookedSeats(event.flightInstanceId(), event.bookedSeats());
    log.info("Synced availableSeats flightInstanceId={} bookedSeats={} (eventId={})", event.flightInstanceId(),
        event.bookedSeats(), event.eventId());
  }
}
