package com.nitditto.event;

import com.nitditto.payload.event.SeatInventoryChangedEvent;
import com.nitditto.repository.FlightInstanceBookedSeats;
import com.nitditto.repository.FlightInstanceCabinRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import lombok.extern.slf4j.Slf4j;

/**
 * Sau commit, đọc lại tổng ghế đã bán của các chuyến vừa đổi rồi báo flight-ops-service (nơi giữ availableSeats để
 * tìm chuyến). Gửi giá trị tuyệt đối đọc sau commit nên event muộn hơn luôn phản ánh trạng thái mới hơn; mất event thì
 * lần đổi kế tiếp của chuyến đó tự sửa lại số.
 */
@Slf4j
@Component
public class SeatInventoryEventProducer {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final FlightInstanceCabinRepository cabinRepository;
  private final String topic;

  public SeatInventoryEventProducer(final KafkaTemplate<String, Object> kafkaTemplate,
      final FlightInstanceCabinRepository cabinRepository,
      @Value("${kafka.topics.seat-inventory-changed}") final String topic) {
    this.kafkaTemplate = kafkaTemplate;
    this.cabinRepository = cabinRepository;
    this.topic = topic;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onSeatInventoryChanged(final SeatInventoryChanged changed) {
    try {
      final List<FlightInstanceBookedSeats> totals =
          this.cabinRepository.sumBookedSeatsByFlightInstanceIds(changed.flightInstanceIds());
      for (final FlightInstanceBookedSeats total : totals) {
        this.send(SeatInventoryChangedEvent.of(total.flightInstanceId(), total.bookedSeats().intValue()));
      }
    } catch (final RuntimeException ex) {
      log.error("Could not publish SeatInventoryChangedEvent flightInstanceIds={}: {}", changed.flightInstanceIds(),
          ex.getMessage(), ex);
    }
  }

  private void send(final SeatInventoryChangedEvent event) {
    final String key = String.valueOf(event.flightInstanceId());
    this.kafkaTemplate.send(this.topic, key, event).whenComplete((result, ex) -> {
      if (ex != null) {
        log.error("Failed to publish SeatInventoryChangedEvent eventId={} flightInstanceId={}", event.eventId(), key,
            ex);
      } else {
        log.info("Published SeatInventoryChangedEvent eventId={} flightInstanceId={} bookedSeats={}",
            event.eventId(), key, event.bookedSeats());
      }
    });
  }
}
