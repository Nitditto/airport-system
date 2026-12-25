package com.nitditto.event;

import com.nitditto.payload.event.FlightInstanceCancelledEvent;
import com.nitditto.payload.event.FlightInstanceRescheduledEvent;
import com.nitditto.service.FlightCancellationService;
import com.nitditto.service.FlightRescheduleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Hãng huỷ một chuyến: ghi nhận trước (bền vững), rồi huỷ booking + hoàn tiền. Phần dở dang do job quét
 * ({@code FlightCancellationSweeper}) làm tiếp, nên không ném lỗi hoàn tiền ra Kafka để retry.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlightEventConsumer {

  private final FlightCancellationService flightCancellationService;
  private final FlightRescheduleService flightRescheduleService;

  @KafkaListener(topics = "${kafka.topics.flight-instance-cancelled}", groupId = "${spring.application.name}")
  public void handleFlightCancelled(final FlightInstanceCancelledEvent event) {
    log.info("Received FlightInstanceCancelledEvent eventId={} flightInstanceId={}", event.eventId(),
        event.flightInstanceId());
    try {
      this.flightCancellationService.register(event.flightInstanceId());
    } catch (final DataIntegrityViolationException ex) {
      // Hai event cùng chuyến tới đồng thời: bản ghi đã có, cứ xử lý tiếp.
      log.debug("Flight {} was registered concurrently", event.flightInstanceId());
    }
    this.flightCancellationService.process(event.flightInstanceId());
  }

  @KafkaListener(topics = "${kafka.topics.flight-instance-rescheduled}", groupId = "${spring.application.name}")
  public void handleFlightRescheduled(final FlightInstanceRescheduledEvent event) {
    log.info("Received FlightInstanceRescheduledEvent eventId={} flightInstanceId={}", event.eventId(),
        event.flightInstanceId());
    this.flightRescheduleService.notifyConfirmedBookings(event);
  }
}
