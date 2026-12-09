package com.nitditto.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Làm tiếp việc huỷ booking của các chuyến bị huỷ mà lần trước dở dang (vd. payment-service tạm lỗi). */
@Slf4j
@Component
@ConditionalOnProperty(name = "booking.flight-cancellation-sweep.enabled", havingValue = "true", matchIfMissing = true)
public class FlightCancellationSweeper {

  private final FlightCancellationService flightCancellationService;
  private final int batchSize;

  public FlightCancellationSweeper(final FlightCancellationService flightCancellationService,
      @Value("${booking.flight-cancellation-sweep.batch-size:20}") final int batchSize) {
    this.flightCancellationService = flightCancellationService;
    this.batchSize = batchSize;
  }

  @Scheduled(fixedDelayString = "${booking.flight-cancellation-sweep.interval-ms:60000}",
      initialDelayString = "${booking.flight-cancellation-sweep.interval-ms:60000}")
  public void run() {
    try {
      final int done = this.flightCancellationService.retryPending(this.batchSize);
      if (done > 0) {
        log.info("Finished cancelling bookings of {} flight(s)", done);
      }
    } catch (final RuntimeException ex) {
      log.error("Cancelled flight sweep failed: {}", ex.getMessage(), ex);
    }
  }
}
