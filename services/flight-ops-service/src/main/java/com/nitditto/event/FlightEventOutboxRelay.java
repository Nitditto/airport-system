package com.nitditto.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.nitditto.model.FlightEventOutbox;
import com.nitditto.repository.FlightEventOutboxRepository;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class FlightEventOutboxRelay {

  private static final int BATCH_SIZE = 100;
  private static final long SEND_TIMEOUT_SECONDS = 10;
  private static final int MAX_ERROR_LENGTH = 500;

  private final FlightEventOutboxRepository repository;
  private final KafkaTemplate<String, Object> kafkaTemplate;

  // READ_COMMITTED: không khoá khoảng trống, nên tạo chuyến mới không phải chờ lượt gửi đang chạy.
  @Scheduled(fixedDelayString = "${flight.outbox.interval-ms:1000}")
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void publishPending() {
    for (final FlightEventOutbox row : this.repository.findNextBatch(PageRequest.of(0, BATCH_SIZE))) {
      // Lỗi thì dừng cả lượt: gửi tiếp dòng sau sẽ đảo thứ tự event của cùng một chuyến.
      if (!this.send(row)) {
        return;
      }
      this.repository.delete(row);
    }
  }

  private boolean send(final FlightEventOutbox row) {
    try {
      final Object event = FlightEventOutboxWriter.JSON.readValue(row.getPayload(), Class.forName(row.getEventType()));
      this.kafkaTemplate.send(row.getTopic(), row.getEventKey(), event).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
      log.info("Published {} to {} (flightInstanceId={})", row.getEventType(), row.getTopic(), row.getEventKey());
      return true;
    } catch (final InterruptedException ex) {
      Thread.currentThread().interrupt();
      return false;
    } catch (final JsonProcessingException | ClassNotFoundException | ExecutionException | TimeoutException
        | RuntimeException ex) {
      row.setAttempts(row.getAttempts() + 1);
      final String error = String.valueOf(ex.getCause() != null ? ex.getCause() : ex);
      row.setLastError(error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH)));
      log.warn("Could not publish flight event {} (attempt {}), will retry: {}", row.getId(), row.getAttempts(),
          row.getLastError());
      return false;
    }
  }
}
